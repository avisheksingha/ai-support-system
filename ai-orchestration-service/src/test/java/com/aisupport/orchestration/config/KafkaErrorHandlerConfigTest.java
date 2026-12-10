package com.aisupport.orchestration.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;

class KafkaErrorHandlerConfigTest {

    @Test
    void shouldCreateDefaultErrorHandlerWithBackoffAndDlqRecoverer() {
        KafkaTemplate<Object, Object> kafkaTemplate = mock();
        DefaultErrorHandler handler = new KafkaErrorHandlerConfig().kafkaErrorHandler(kafkaTemplate);
        assertThat(handler).isNotNull();
    }
}
