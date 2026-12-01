package com.aisupport.analysis.outbox;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    List<OutboxEvent> findTop50ByStatusOrderByCreatedAtAsc(OutboxEvent.Status status);

    List<OutboxEvent> findByStatus(OutboxEvent.Status status);

    List<OutboxEvent> findByStatusAndRetryCountLessThan(
            OutboxEvent.Status status, int maxRetries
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