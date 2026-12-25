package com.tasker.demo;

import com.tasker.exception.ApiException;
import com.tasker.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.List;

/** Comes after the login check. It closes everything a demo must not have, and counts requests. */
@Component
@Profile("demo")
@Order(0)
public class DemoDoor extends OncePerRequestFilter {

    /** Admin pages, real sign-up and login, ID photos, and changing where money goes. */
    static final List<String> CLOSED = List.of("/api/v1/admin", "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/password-reset",
            "/api/v1/me/application", "/api/v1/me/payout-number", "/api/v1/me/fcm-token");
    /** One photo and a little text. */
    private static final long LARGEST = 1_300_000;

    private final DemoLimits limits;
    private final HandlerExceptionResolver resolver;

    DemoDoor(DemoLimits limits, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.limits = limits;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain next) throws ServletException, IOException {
        Authentication login = SecurityContextHolder.getContext().getAuthentication();
        String visitor = login != null && login.getPrincipal() instanceof UserPrincipal person ? person.getId().toString() : null;
        boolean reads = request.getMethod().equals("GET");
        String path = request.getServletPath();
        try {
            if (CLOSED.stream().anyMatch(closed -> path.equals(closed) || path.startsWith(closed + "/"))) {
                throw new ApiException(HttpStatus.FORBIDDEN, "NOT_IN_THE_DEMO", "This is not part of the demo.");
            }
            if (!reads && (request.getContentLengthLong() > LARGEST || request.getHeader("Transfer-Encoding") != null)) {
                throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "TOO_LARGE", "That is too large for the demo.");
            }
            limits.call(visitor == null ? request.getRemoteAddr() : visitor, visitor != null, !reads);
        } catch (ApiException e) {
            resolver.resolveException(request, response, null, e);
            return;
        }
        // The usual limits per network then count for this visitor alone, and not for a whole phone company.
        next.doFilter(visitor == null ? request : new HttpServletRequestWrapper(request) {
            @Override public String getRemoteAddr() { return "visitor " + visitor; }
        }, response);
    }
}
