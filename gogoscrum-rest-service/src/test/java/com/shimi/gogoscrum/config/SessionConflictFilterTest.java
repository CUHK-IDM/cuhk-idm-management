package com.shimi.gogoscrum.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.data.redis.RedisSessionRepository;

class SessionConflictFilterTest {
    private final SessionConflictFilter filter = new SessionConflictFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/projects");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    private IllegalStateException expired() {
        var ex = new IllegalStateException("Session was invalidated");
        ex.setStackTrace(new StackTraceElement[]{
                new StackTraceElement(RedisSessionRepository.class.getName(), "save", "RedisSessionRepository.java", 129)});
        return ex;
    }

    @Test
    void conflictDoesNotReturnOldDataOrSessionCookie() throws Exception {
        filter.doFilter(request, response, (req, res) -> {
            response.setHeader("Set-Cookie", "SESSION=old");
            response.getWriter().write("previous user data");
            throw expired();
        });
        assertEquals(409, response.getStatus());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertNull(response.getHeader("Set-Cookie"));
        assertTrue(response.getContentAsString().contains("deliverySessionChanged"));
        assertFalse(response.getContentAsString().contains("previous user data"));
        assertNull(request.getSession(false));
    }

    @Test
    void unrelatedFailuresAndCommittedResponsesAreNotRewritten() {
        var other = new IllegalStateException("Session was invalidated");
        assertSame(other, assertThrows(IllegalStateException.class,
                () -> filter.doFilter(request, response, (req, res) -> { throw other; })));
        response.setCommitted(true);
        assertThrows(IllegalStateException.class,
                () -> filter.doFilter(request, response, (req, res) -> { throw expired(); }));
    }

    @Test
    void normalResponsesPassThrough() throws Exception {
        filter.doFilter(request, response, (req, res) -> res.getWriter().write("ok"));
        assertEquals(200, response.getStatus());
        assertEquals("ok", response.getContentAsString());
    }
}
