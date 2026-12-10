package com.aisupport.gateway.filter;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;

import com.aisupport.common.exception.ErrorResponse;
import com.aisupport.common.security.CommonSecurityEndpoints;
import com.aisupport.common.security.JwtUtil;
import com.aisupport.common.security.SecurityConstants;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

@Component
@Slf4j
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {
	
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final JwtUtil jwtUtil;
    private final long refreshThresholdSeconds;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * Public authentication endpoints (register/login/refresh) that bypass JWT validation.
     * Not part of CommonSecurityEndpoints.PUBLIC — those cover swagger/actuator only.
     */
    private static final List<String> PUBLIC_AUTH_ENDPOINTS = List.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh"
    );

    /**
     * Service-specific public endpoints accessible without authentication.
     */
    private static final List<String> SERVICE_SPECIFIC_PUBLIC_ENDPOINTS = List.of(
            "/*/v3/api-docs",
            "/*/v3/api-docs/**",
            "/*/swagger-ui/**",
            "/*/swagger-ui.html",
            "/ws/**"
    );

    /**
     * Combined set of all public endpoint patterns checked on every request.
     */
    private static final List<String> ALL_PUBLIC_ENDPOINTS = Stream.of(
            PUBLIC_AUTH_ENDPOINTS.stream(),
            CommonSecurityEndpoints.PUBLIC.stream(),
            SERVICE_SPECIFIC_PUBLIC_ENDPOINTS.stream()
    ).flatMap(s -> s).toList();
    
    // Constructor for JwtAuthenticationFilter that initializes the JwtUtil and refresh threshold.
    public JwtAuthenticationFilter(
            @Value("${app.jwt.secret}") String secret,
            @Value("${jwt.refresh-threshold-seconds:120}") long refreshThresholdSeconds) {
    	
        this.jwtUtil = new JwtUtil(secret);
        this.refreshThresholdSeconds = refreshThresholdSeconds;
    }

    /**
	 * Filters incoming requests to validate JWT tokens and set user information in headers.
	 *
	 * @param exchange the current server exchange
	 * @param chain    the gateway filter chain
	 * @return a Mono that completes when the filter processing is done
	 */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {

        // Unconditionally strip client-supplied identity headers before any routing or public-path bypass
        exchange = exchange.mutate()
                .request(builder -> builder.headers(headers -> {
                    headers.remove(SecurityConstants.HEADER_USER_ID);
                    headers.remove(SecurityConstants.HEADER_USER_ROLE);
                    headers.remove(SecurityConstants.HEADER_USER_EMAIL);
                    headers.remove(SecurityConstants.HEADER_USER_NAME);
                }))
                .build();

        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // Block external access to service-internal endpoints (including discovery-locator paths)
        if (PATH_MATCHER.match("/api/internal/**", path)
                || PATH_MATCHER.match("/*/api/internal/**", path)) {
            return onError(exchange,
                    "Internal endpoints are not externally accessible",
                    HttpStatus.FORBIDDEN);
        }

        boolean isPublic = ALL_PUBLIC_ENDPOINTS.stream()
                .anyMatch(pattern -> PATH_MATCHER.match(pattern, path));

        if (isPublic) {
            return chain.filter(exchange);
        }

        String authHeader = request.getHeaders()
                .getFirst(SecurityConstants.AUTHORIZATION_HEADER);

        if (authHeader == null || !authHeader.startsWith(SecurityConstants.BEARER_PREFIX)) {
            
        	return onError(exchange,
            		"Missing or invalid Authorization header",
            		HttpStatus.UNAUTHORIZED);
        }

        String token = authHeader.substring(SecurityConstants.BEARER_PREFIX.length());

        final Claims claims;
        try {
            claims = jwtUtil.parseClaims(token);
        } catch (JwtException | IllegalArgumentException e) {
            return onError(exchange,
                    "Invalid JWT token",
                    HttpStatus.UNAUTHORIZED);
        }

        Instant expiration = claims.getExpiration().toInstant();
        long remainingSeconds = Duration.between(Instant.now(), expiration).getSeconds();

        if (remainingSeconds <= refreshThresholdSeconds) {
            exchange.getResponse().getHeaders().add(
                    SecurityConstants.HEADER_ACCESS_TOKEN_REFRESH,
                    "true");
        }

        String userId = claims.getSubject();
        String role = claims.get("role", String.class);
        String email = claims.get("email", String.class);
        String name = claims.get("name", String.class);

        exchange = exchange.mutate()
                .request(builder -> builder
                        .headers(headers -> {
                            headers.set(SecurityConstants.HEADER_USER_ID, userId);
                            headers.set(SecurityConstants.HEADER_USER_ROLE, role);
                            headers.set(SecurityConstants.HEADER_USER_EMAIL, email);
                            if (name != null) {
                                headers.set(SecurityConstants.HEADER_USER_NAME, name);
                            }
                        }))
                .build();

        return chain.filter(exchange);
    }

    /**
	 * Handles authentication errors by logging the error and setting the appropriate HTTP status code in the response.
	 *
	 * @param exchange the current server exchange
	 * @param message  the error message to log
	 * @param status   the HTTP status to set in the response
	 * @return a Mono that completes when the response is set
	 */
    private Mono<Void> onError(ServerWebExchange exchange, String message, HttpStatus status) {

		log.warn("Authentication failed: {} ({})", message, status.value());
		
		ServerHttpResponse response = exchange.getResponse();
		response.setStatusCode(status);
		response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

		ErrorResponse errorBody = ErrorResponse.of(
				status.value(),
				status.getReasonPhrase(),
				message,
				exchange.getRequest().getURI().getPath());
		try {
			byte[] bytes = objectMapper.writeValueAsBytes(errorBody);
			return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
		} catch (JsonProcessingException e) {
			log.error("Failed to serialize error response", e);
			return response.setComplete();
		}
	}

    /**
	 * Specifies the order of this filter. A lower value means higher priority.
	 *
	 * @return the order of this filter
	 */
    @Override
    public int getOrder() {
    	return Ordered.HIGHEST_PRECEDENCE; // Execute before routing
    }
}
