package com.aisupport.orchestration.infrastructure.persistence.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aisupport.orchestration.infrastructure.persistence.entity.WorkflowExecutionEntity;

public interface WorkflowExecutionRepository extends JpaRepository<WorkflowExecutionEntity, String> {
    Optional<WorkflowExecutionEntity> findByCorrelationId(String correlationId);
    Optional<WorkflowExecutionEntity> findByTicketId(Long ticketId);
    boolean existsByTicketIdAndDefinitionIdAndVersion(Long ticketId, String definitionId, Integer version);
}
