package com.aisupport.gateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.reactive.CorsWebFilter;

import reactor.core.publisher.Mono;

class CorsConfigTest {

    @Test
    void shouldAllowConfiguredOriginAndRejectWildcardOrigin() {
        CorsWebFilter filter = new CorsConfig().corsWebFilter("http://localhost:5173, https://app.example.com");

        MockServerWebExchange allowedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost:8080/api/v1/tickets")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .build());
        filter.filter(allowedExchange, ex -> Mono.empty()).block();
        assertEquals("http://localhost:5173",
                allowedExchange.getResponse().getHeaders().getAccessControlAllowOrigin());

        MockServerWebExchange disallowedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost:8080/api/v1/tickets")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .build());
        filter.filter(disallowedExchange, ex -> Mono.empty()).block();
        assertNull(disallowedExchange.getResponse().getHeaders().getAccessControlAllowOrigin());
    }
}
