package com.shimi.gogoscrum.delivery;

import com.shimi.gogoscrum.user.model.User;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class SessionGuard extends OncePerRequestFilter {
  private final Delivery d;

  public SessionGuard(Delivery d) {
    this.d = d;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof User user) {
      var path = req.getRequestURI();
      if (!d.any(
          "SELECT 1 FROM user WHERE enabled=1 AND id=? AND session_epoch=? AND admin=?",
          user.getId(),
          user.getSessionEpoch(),
          user.isAdmin())) {
        if (req.getSession(false) != null) req.getSession(false).invalidate();
        SecurityContextHolder.clearContext();
        res.setStatus(401);
        return;
      }
      if (user.getMustChangePassword()
          && !java.util.Set.of("/users/my/pwd", "/csrf", "/logout").contains(path)) {
        res.setStatus(403);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"code\":\"deliveryPassword\",\"message\":\"请先修改临时密码\"}");
        return;
      }
      if (path.startsWith("/websocket/")) {
        String[] ids = path.split("/");
        // sprintId=0 表示连接整个项目（看板/通知），只校验项目成员；其余校验迭代归属。
        long sprintId = Long.parseLong(ids[3]);
        boolean allowed =
            sprintId == 0
                ? d.any(
                    "SELECT 1 FROM project_member WHERE project_id=? AND user_id=?",
                    ids[2], user.getId())
                : d.any(
                    "SELECT 1 FROM project_member m JOIN sprint s ON s.project_id=m.project_id WHERE"
                        + " m.project_id=? AND s.id=? AND m.user_id=?",
                    ids[2], ids[3], user.getId());
        if (ids.length != 4 || !allowed) {
          res.setStatus(403);
          return;
        }
      }
    }
    chain.doFilter(req, res);
  }
}
