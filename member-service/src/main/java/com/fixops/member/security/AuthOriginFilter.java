package com.fixops.member.security;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

public class AuthOriginFilter extends OncePerRequestFilter {
    private final Set<String> allowedOrigins;
    private static final Set<String> AUTH_PATHS = Set.of(
            "/members/household/activate", "/members/household/password/reset", "/members/me/login-id", "/members/login", "/members/signup", "/members/refresh",
            "/members/logout", "/members/logout-all", "/members/clear-cookie",
            "/members/password/change", "/members/password/reset/request", "/members/password/reset/verify", "/members/password/reset/confirm", "/members/email/find/request", "/members/email/find/verify",
            "/members/sessions/revoke", "/members/sessions/revoke-others");

    public AuthOriginFilter(String origins) {
        this.allowedOrigins = Arrays.stream(origins.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !AUTH_PATHS.contains(request.getServletPath());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        if (origin == null || !allowedOrigins.contains(origin) || !"1".equals(request.getHeader("X-FixOps-CSRF"))) {
            AuthSecurityErrors.write(request, response, 403, "CSRF_REJECTED", "허용되지 않은 인증 요청입니다.");
            return;
        }
        chain.doFilter(request, response);
    }
}
