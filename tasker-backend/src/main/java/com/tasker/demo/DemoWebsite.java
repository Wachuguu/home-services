package com.tasker.demo;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** The demo serves the website from the same address. All addresses of the server keep their own rules (SecurityConfig). */
@Configuration
@Profile("demo")
public class DemoWebsite {

    @Bean
    @Order(1)
    SecurityFilterChain website(HttpSecurity http) throws Exception {
        return http.securityMatcher(request -> {
                    String path = request.getRequestURI();
                    return path.equals("/api/v1/demo/start") || !path.startsWith("/api") && !path.startsWith("/actuator");
                })
                .csrf(AbstractHttpConfigurer::disable) // no cookie counts here
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers.cacheControl(HeadersConfigurer.CacheControlConfig::disable))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    /** Asks search engines not to list any page. robots.txt must not forbid the visit, or they would never read this. */
    @Component
    @Profile("demo")
    @Order(Ordered.HIGHEST_PRECEDENCE)
    static class NotInSearch extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain next) throws ServletException, IOException {
            response.setHeader("X-Robots-Tag", "noindex, nofollow, noarchive");
            next.doFilter(request, response);
        }
    }
}
