package com.boloenglish.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A fixed one-minute window per signed-in user (per IP when signed out) over the endpoints that cost something:
 * sign-in attempts and every call that reaches an AI provider. In memory, so it is per server instance.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private final int perMinute;
    private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private volatile long window = System.currentTimeMillis() / 60_000;

    public RateLimitFilter(@Value("${app.rate-limit-per-minute}") int perMinute) {
        this.perMinute = perMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean limited = path.startsWith("/api/auth/") || path.startsWith("/api/speech/") || path.startsWith("/api/sessions")
                || path.startsWith("/api/dictionary/");
        return !limited || !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = System.currentTimeMillis() / 60_000;
        if (now != window) {
            window = now;
            counts.clear();
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String who = auth instanceof JwtAuthenticationToken jwt ? "u:" + jwt.getName() : "ip:" + request.getRemoteAddr();
        if (counts.computeIfAbsent(who, k -> new AtomicInteger()).incrementAndGet() > perMinute) {
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":{\"status\":429,\"message\":\"Too many requests. Wait a minute and try again.\"}}");
            return;
        }
        chain.doFilter(request, response);
    }
}
