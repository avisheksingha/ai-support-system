package com.aisupport.gateway.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import com.aisupport.common.security.SecurityConstants;

@Configuration
public class CorsConfig {

    @Bean
    CorsWebFilter corsWebFilter(
            @Value("${CORS_ALLOWED_ORIGINS:http://localhost:5173}") String allowedOrigins) {
        CorsConfiguration corsConfig = new CorsConfiguration();

        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        corsConfig.setAllowedOriginPatterns(origins);
        
        // Allow standard HTTP methods
        corsConfig.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        
        // Allow all headers (including Authorization and Content-Type)
        corsConfig.setAllowedHeaders(List.of("*"));
        
        // Crucial: If you are passing Authorization headers for JWTs, this must be true
        corsConfig.setAllowCredentials(true); 
        
        // Expose custom headers to the frontend so they can be read by JS
        corsConfig.setExposedHeaders(List.of(SecurityConstants.HEADER_ACCESS_TOKEN_REFRESH));
        
        // Cache the preflight response for 1 hour
        corsConfig.setMaxAge(3600L);

        // Apply this CORS configuration to all Gateway routes
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfig);

        return new CorsWebFilter(source);
    }
}
