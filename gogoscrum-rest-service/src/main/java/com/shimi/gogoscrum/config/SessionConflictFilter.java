package com.shimi.gogoscrum.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A concurrent login can rotate the session ID while a previous request is finishing.
 * SessionRepositoryFilter commits outside MVC, so a controller advice cannot catch this race.
 */
@Component
@Order(SessionRepositoryFilter.DEFAULT_ORDER - 1)
public class SessionConflictFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (IllegalStateException ex) {
            if (response.isCommitted() || !invalidatedOnSave(ex)) {
                throw ex;
            }
            // Discard stale content and Set-Cookie headers. Never recreate a revoked session or replay a write.
            response.reset();
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Cache-Control", "no-store");
            response.getWriter().write(
                    "{\"code\":\"deliverySessionChanged\",\"message\":\"登录状态已变化，请刷新页面确认操作结果。\"}");
        }
    }

    // Spring Session Redis 3.5 throws a generic IllegalStateException for this particular conflict.
    private static boolean invalidatedOnSave(IllegalStateException ex) {
        var stack = ex.getStackTrace();
        return "Session was invalidated".equals(ex.getMessage()) && stack.length > 0
                && stack[0].getClassName().equals(RedisSessionRepository.class.getName())
                && stack[0].getMethodName().equals("save");
    }
}
