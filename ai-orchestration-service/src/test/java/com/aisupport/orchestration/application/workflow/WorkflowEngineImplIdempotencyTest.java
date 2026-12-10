package com.aisupport.orchestration.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.aisupport.orchestration.domain.workflow.WorkflowContext;
import com.aisupport.orchestration.domain.workflow.WorkflowDefinition;
import com.aisupport.orchestration.infrastructure.persistence.repository.WorkflowCheckpointRepository;
import com.aisupport.orchestration.infrastructure.persistence.repository.WorkflowExecutionRepository;

class WorkflowEngineImplIdempotencyTest {

    @Test
    void execute_shouldCheckIdempotencyByTicketIdDefinitionIdAndDefinitionVersion() {
        WorkflowFactory factory = mock(WorkflowFactory.class);
        StepExecutor stepExecutor = mock(StepExecutor.class);
        WorkflowExecutionRepository executionRepository = mock(WorkflowExecutionRepository.class);
        WorkflowCheckpointRepository checkpointRepository = mock(WorkflowCheckpointRepository.class);

        WorkflowDefinition definition = mock(WorkflowDefinition.class);
        when(definition.getVersion()).thenReturn(2);
        when(factory.create("analyze-ticket")).thenReturn(definition);
        when(executionRepository.existsByTicketIdAndDefinitionIdAndVersion(42L, "analyze-ticket", 2))
                .thenReturn(true);

        WorkflowEngineImpl engine = new WorkflowEngineImpl(
                factory, stepExecutor, List.of(), executionRepository, checkpointRepository);

        WorkflowContext context = WorkflowContext.builder()
                .ticketId(42L)
                .correlationId("corr-any")
                .executionId("exec-1")
                .build();

        WorkflowExecutionResult result = engine.execute("analyze-ticket", context);

        assertThat(result.getStatus()).isEqualTo(WorkflowStatus.SKIPPED);
        verify(executionRepository).existsByTicketIdAndDefinitionIdAndVersion(42L, "analyze-ticket", 2);
    }
}
