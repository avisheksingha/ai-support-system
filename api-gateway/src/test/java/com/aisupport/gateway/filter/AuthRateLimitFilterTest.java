package com.aisupport.gateway.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import org.springframework.mock.web.server.MockServerWebExchange;

import reactor.core.publisher.Mono;

class AuthRateLimitFilterTest {

    @Test
    void shouldAllowRequestsWithinLimitAndRejectExcessWith429() {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(2, 60);

        for (int i = 0; i < 2; i++) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.post("/api/v1/auth/login")
                            .remoteAddress(new InetSocketAddress("10.0.0.1", 12345))
                            .build());
            filter.filter(exchange, ex -> Mono.empty()).block();
            assertNull(exchange.getResponse().getStatusCode());
        }

        MockServerWebExchange blockedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/auth/login")
                        .remoteAddress(new InetSocketAddress("10.0.0.1", 12345))
                        .build());
        filter.filter(blockedExchange, ex -> Mono.empty()).block();

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, blockedExchange.getResponse().getStatusCode());
        String body = ((MockServerHttpResponse) blockedExchange.getResponse()).getBodyAsString().block();
        assertTrue(body.contains("\"status\":429"));

        // Different client IP should still be allowed
        MockServerWebExchange otherIpExchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/auth/login")
                        .remoteAddress(new InetSocketAddress("10.0.0.2", 12345))
                        .build());
        filter.filter(otherIpExchange, ex -> Mono.empty()).block();
        assertNull(otherIpExchange.getResponse().getStatusCode());
    }
}
