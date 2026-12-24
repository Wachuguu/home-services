package com.tasker.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Which websites may call the API from a browser. None by default, because our website is served
 * from the same address as the API. Never "all".
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(@Value("${app.web.allowed-origins:}") List<String> origins) {
        CorsConfiguration rules = new CorsConfiguration();
        // A pattern is only used in development, where the browser picks any free port on this computer.
        rules.setAllowedOriginPatterns(origins);
        rules.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        rules.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Client"));
        rules.setAllowCredentials(true); // the login cookie, only for the addresses above
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", rules);
        return source;
    }
}
