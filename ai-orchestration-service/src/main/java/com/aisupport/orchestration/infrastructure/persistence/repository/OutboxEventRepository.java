package com.aisupport.orchestration.infrastructure.persistence.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.aisupport.common.enums.OutboxStatus;
import com.aisupport.orchestration.infrastructure.persistence.entity.OutboxEventEntity;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, String> {	

	List<OutboxEventEntity> findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus status);
	
	List<OutboxEventEntity> findByStatus(OutboxStatus status);

    List<OutboxEventEntity> findByStatusAndRetryCountLessThan(
    		OutboxStatus status, int maxRetries
    );

    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'PENDING' OR (status = 'FAILED' AND retry_count < :maxRetries)
            ORDER BY created_at ASC
            LIMIT 50
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventEntity> findClaimableEvents(@Param("maxRetries") int maxRetries);

    @Transactional
    @Modifying
    int deleteByStatusAndProcessedAtBefore(OutboxStatus status, Instant cutoff);
    
    List<OutboxEventEntity> findByAggregateTypeOrderByCreatedAtAsc(String aggregateType);
}
