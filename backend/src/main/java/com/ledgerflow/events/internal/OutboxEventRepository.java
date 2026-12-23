package com.ledgerflow.events.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    @Query("SELECT COALESCE(MAX(e.sequence), 0) FROM OutboxEventEntity e WHERE e.paymentId = :paymentId")
    long findMaxSequenceByPaymentId(@Param("paymentId") UUID paymentId);

    /**
     * Fetches the earliest PENDING event per payment_id so per-payment ordering is preserved
     * across multiple publisher instances using SKIP LOCKED.
     */
    @Query(value = """
            SELECT o.* FROM outbox_events o
            WHERE o.publish_status = 'PENDING'
              AND NOT EXISTS (
                  SELECT 1 FROM outbox_events prev
                  WHERE prev.payment_id = o.payment_id
                    AND prev.publish_status = 'PENDING'
                    AND prev.sequence < o.sequence
              )
            ORDER BY o.created_at ASC
            LIMIT :batchSize
            FOR UPDATE OF o SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventEntity> lockNextPendingBatch(@Param("batchSize") int batchSize);

    long countByPublishStatus(String publishStatus);
}
