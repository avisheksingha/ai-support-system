package com.aisupport.ticket.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.aisupport.common.enums.OutboxStatus;
import com.aisupport.common.event.EventType;
import com.aisupport.common.event.TicketCreatedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class OutboxEventPublisherTest {

    @Mock
    private OutboxEventRepository repository;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private PlatformTransactionManager transactionManager;

    private OutboxEventPublisher publisher;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        publisher = new OutboxEventPublisher(
                repository, objectMapper, kafkaTemplate, new TransactionTemplate(transactionManager));
    }

    @Test
    void publishEvents_shouldRetryFailedEventsBelowRetryLimit() throws JsonProcessingException {
        OutboxEvent failedEvent = OutboxEvent.builder()
                .id("evt-1")
                .aggregateType("TICKET")
                .aggregateId("42")
                .eventType(EventType.TICKET_CREATED)
                .payload("{\"ticketId\":42}")
                .status(OutboxStatus.FAILED)
                .retryCount(1)
                .build();
        failedEvent.setCreatedAt(Instant.now().minus(1, ChronoUnit.MINUTES));

        when(repository.findClaimableEvents(OutboxEvent.MAX_RETRIES))
                .thenReturn(List.of(failedEvent));

        TicketCreatedEvent payload = TicketCreatedEvent.builder()
                .ticketId(42L)
                .ticketNumber("TKT-42")
                .subject("subject")
                .message("message")
                .createdAt(Instant.now())
                .build();

        when(objectMapper.readValue(anyString(), eq(TicketCreatedEvent.class)))
                .thenReturn(payload);

        SendResult<String, Object> sendResult = new SendResult<>(
                new ProducerRecord<>("ticket-created", "evt-1", payload),
                null);
        CompletableFuture<SendResult<String, Object>> result =
                CompletableFuture.completedFuture(sendResult);
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, Object>>any()))
                .thenReturn(result);

        publisher.publishEvents();

        verify(repository).findClaimableEvents(OutboxEvent.MAX_RETRIES);
        verify(repository).save(failedEvent);
        verify(transactionManager, times(2)).commit(any());
        assertThat(failedEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(failedEvent.getProcessedAt()).isNotNull();
    }
}
