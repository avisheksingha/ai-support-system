package com.aisupport.gateway.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void shouldPreserveInboundCorrelationIdAndEchoOnResponse() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/v1/tickets")
                .header(CorrelationIdFilter.CORRELATION_ID_HEADER, "inbound-corr-123")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, ex -> {
            forwarded.set(ex);
            return Mono.empty();
        }).block();

        assertEquals("inbound-corr-123",
                forwarded.get().getRequest().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_ID_HEADER));
        assertEquals("inbound-corr-123",
                exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_ID_HEADER));
    }

    @Test
    void shouldGenerateCorrelationIdWhenAbsentAndEchoOnResponse() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/v1/tickets").build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, ex -> {
            forwarded.set(ex);
            return Mono.empty();
        }).block();

        String generated = forwarded.get().getRequest().getHeaders()
                .getFirst(CorrelationIdFilter.CORRELATION_ID_HEADER);
        assertNotNull(generated);
        assertFalse(generated.isBlank());
        assertEquals(generated,
                exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_ID_HEADER));
    }
}
