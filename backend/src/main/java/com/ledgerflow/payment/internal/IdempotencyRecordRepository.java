package com.ledgerflow.payment.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecordEntity, UUID> {

    Optional<IdempotencyRecordEntity> findByMerchantIdAndOperationAndIdempotencyKey(
            UUID merchantId, String operation, String idempotencyKey);

    @Query("SELECT r FROM IdempotencyRecordEntity r WHERE r.status = 'IN_PROGRESS' AND r.lockedAt < :cutoff")
    List<IdempotencyRecordEntity> findStuckInProgress(@Param("cutoff") Instant cutoff);
}
