package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.num;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shimi.gogoscrum.user.model.User;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/** Only this stateless chain accepts a personal token. Session endpoints keep CSRF. */
@Configuration
public class DeveloperSecurity {
  record Grant(long tokenId, Set<String> projects, Set<String> scopes, long expires) {
    boolean has(String scope) {
      return scopes.contains(scope);
    }

    void check(long p, String scope) {
      if (!projects.contains("" + p) || !has(scope))
        throw new ApiProblem(403, "SCOPE_DENIED", "", "令牌未授权本项目或权限 " + scope);
    }
  }

  static Grant grant() {
    var details = SecurityContextHolder.getContext().getAuthentication().getDetails();
    if (details instanceof Grant g) return g;
    throw new ApiProblem(401, "TOKEN_MISSING", "", "请提供个人访问令牌");
  }

  @Bean
  @Order(1)
  SecurityFilterChain developerChain(HttpSecurity http, Delivery d, UserDetailsService users)
      throws Exception {
    return http.securityMatcher("/developer/v1/me", "/developer/v1/projects/**")
        .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(c -> c.disable())
        .csrf(c -> c.disable())
        .logout(c -> c.disable())
        .authorizeHttpRequests(c -> c.anyRequest().authenticated())
        .addFilterBefore(
            new OncePerRequestFilter() {
              protected void doFilterInternal(
                  HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                  throws IOException, ServletException {
                res.setHeader("Cache-Control", "no-store");
                try {
                  String header = req.getHeader("Authorization");
                  if (header == null) throw denied("TOKEN_MISSING", "请通过安全凭据输入框提供个人令牌");
                  if (req.getRequestedSessionId() != null
                      || Collections.list(req.getHeaders("Authorization")).size() != 1)
                    throw denied("TOKEN_INVALID", "请单独使用个人令牌，不携带会话");
                  if (!header.matches("Bearer mgp_[a-zA-Z0-9_-]{43}"))
                    throw denied("TOKEN_INVALID", "令牌无效");
                  var rows =
                      d.db.queryForList(
                          """
SELECT t.*,u.username FROM personal_access_token t JOIN user u ON u.id=t.user_id
WHERE digest=?
""",
                          PersonalTokens.hash(header.substring(7)));
                  if (rows.isEmpty()) throw denied("TOKEN_INVALID", "令牌无效");
                  var t = rows.getFirst();
                  if (Boolean.TRUE.equals(t.get("revoked")) || "1".equals("" + t.get("revoked")))
                    throw denied("TOKEN_REVOKED", "令牌已撤销，请重新生成");
                  if (num(t.get("expires_ms")) <= System.currentTimeMillis())
                    throw denied("TOKEN_EXPIRED", "令牌已过期，请到个人设置 → 开发者令牌重新生成");
                  var user = (User) users.loadUserByUsername(t.get("username").toString());
                  if (!user.isEnabled()
                      || user.getMustChangePassword()
                      || user.getSessionEpoch() != num(t.get("session_epoch"))
                      || user.getId() != num(t.get("user_id")))
                    throw denied("TOKEN_REVOKED", "账号状态已变化，请重新登录平台");
                  long id = num(t.get("id"));
                  var grant =
                      new Grant(
                          id,
                          Set.of(t.get("project_ids").toString().split(",")),
                          Set.of(t.get("scopes").toString().split(",")),
                          num(t.get("expires_ms")));
                  var auth =
                      UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
                  auth.setDetails(grant);
                  var context = SecurityContextHolder.createEmptyContext();
                  context.setAuthentication(auth);
                  SecurityContextHolder.setContext(context);
                  d.db.update(
                      "UPDATE personal_access_token SET last_used_ms=? WHERE id=?",
                      System.currentTimeMillis(),
                      id);
                } catch (ApiProblem e) {
                  res.setStatus(e.status);
                  res.setContentType("application/json;charset=UTF-8");
                  res.setHeader("WWW-Authenticate", "Bearer");
                  new ObjectMapper().writeValue(res.getOutputStream(), e.body());
                  return;
                }
                chain.doFilter(req, res);
              }
            },
            AuthorizationFilter.class)
        .build();
  }

  static ApiProblem denied(String code, String message) {
    return new ApiProblem(401, code, "", message);
  }
}
