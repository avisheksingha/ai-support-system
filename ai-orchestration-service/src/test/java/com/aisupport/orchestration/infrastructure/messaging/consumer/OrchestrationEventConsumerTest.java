package com.aisupport.orchestration.infrastructure.messaging.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.aisupport.common.constants.HttpHeaders;
import com.aisupport.common.constants.KafkaTopics;
import com.aisupport.common.event.TicketCreatedEvent;
import com.aisupport.orchestration.application.workflow.WorkflowEngine;
import com.aisupport.orchestration.application.workflow.WorkflowExecutionResult;
import com.aisupport.orchestration.application.workflow.WorkflowStatus;
import com.aisupport.orchestration.application.workflow.WorkflowTriggerRegistry;
import com.aisupport.orchestration.domain.workflow.WorkflowContext;
import com.aisupport.orchestration.infrastructure.persistence.entity.WorkflowExecutionEntity;
import com.aisupport.orchestration.infrastructure.persistence.repository.WorkflowExecutionRepository;

class OrchestrationEventConsumerTest {

    private WorkflowTriggerRegistry triggerRegistry;
    private WorkflowEngine workflowEngine;
    private WorkflowExecutionRepository executionRepository;
    private OrchestrationEventConsumer consumer;

    @BeforeEach
    void setUp() {
        triggerRegistry = mock(WorkflowTriggerRegistry.class);
        workflowEngine = mock(WorkflowEngine.class);
        executionRepository = mock(WorkflowExecutionRepository.class);
        consumer = new OrchestrationEventConsumer(triggerRegistry, workflowEngine, executionRepository);
    }

    @Test
    void onTicketCreated_whenRedeliveredEvenWithDifferentCorrelationId_shouldNotDoubleExecute() {
        TicketCreatedEvent event = TicketCreatedEvent.builder()
                .ticketId(42L)
                .ticketNumber("TKT-42")
                .subject("Payment failed")
                .message("Charged twice")
                .createdAt(Instant.now())
                .build();

        ConsumerRecord<String, TicketCreatedEvent> firstDelivery =
                new ConsumerRecord<>(KafkaTopics.TICKET_CREATED, 0, 1L, "42", event);
        firstDelivery.headers().add(HttpHeaders.CORRELATION_ID, "corr-1".getBytes(StandardCharsets.UTF_8));

        ConsumerRecord<String, TicketCreatedEvent> redelivery =
                new ConsumerRecord<>(KafkaTopics.TICKET_CREATED, 0, 1L, "42", event);
        redelivery.headers().add(HttpHeaders.CORRELATION_ID, "corr-2".getBytes(StandardCharsets.UTF_8));

        when(triggerRegistry.getWorkflowIdForTrigger(KafkaTopics.TICKET_CREATED)).thenReturn("analyze-ticket");
        when(executionRepository.findByTicketId(42L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new WorkflowExecutionEntity()));
        when(workflowEngine.execute(eq("analyze-ticket"), any(WorkflowContext.class)))
                .thenReturn(WorkflowExecutionResult.builder().status(WorkflowStatus.SUCCESS).build());

        consumer.onTicketCreated(firstDelivery);
        consumer.onTicketCreated(redelivery);

        verify(workflowEngine, times(1)).execute(eq("analyze-ticket"), any(WorkflowContext.class));
        assertThat(true).isTrue();
    }
}
