package com.aisupport.ticket.outbox;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.aisupport.common.enums.OutboxStatus;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {
	List<OutboxEvent> findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus status);
	
	List<OutboxEvent> findByStatus(OutboxStatus status);

    List<OutboxEvent> findByStatusAndRetryCountLessThan(
    		OutboxStatus status, int maxRetries
    );

    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'PENDING' OR (status = 'FAILED' AND retry_count < :maxRetries)
            ORDER BY created_at ASC
            LIMIT 50
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findClaimableEvents(@Param("maxRetries") int maxRetries);
}
