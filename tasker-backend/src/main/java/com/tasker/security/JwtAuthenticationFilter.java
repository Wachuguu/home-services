package com.tasker.security;

import com.tasker.account.Sessions;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.List;

/** Reads the access token and asks the database if that login still counts. */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokens;
    private final Sessions sessions;
    private final HandlerExceptionResolver resolver;

    public JwtAuthenticationFilter(JwtTokenProvider tokens, Sessions sessions,
                                   @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.tokens = tokens;
        this.sessions = sessions;
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain next)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                tokens.read(header.substring(7))
                        .flatMap(token -> sessions.personIn(token.sessionId(), token.userId()))
                        .ifPresent(person -> SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(person, null,
                                        List.of(new SimpleGrantedAuthority("ROLE_" + person.getRole().name())))));
            } catch (RuntimeException e) {
                // Our problem, not theirs. Answering "log in again" here would throw everyone out when the database is busy.
                resolver.resolveException(request, response, null, e);
                return;
            }
        }
        next.doFilter(request, response);
    }
}
