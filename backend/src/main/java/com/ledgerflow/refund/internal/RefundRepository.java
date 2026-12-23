package com.ledgerflow.refund.internal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<RefundEntity, UUID> {

    Optional<RefundEntity> findByIdAndMerchantId(UUID id, UUID merchantId);

    Page<RefundEntity> findByMerchantId(UUID merchantId, Pageable pageable);

    @Query("SELECT COALESCE(SUM(r.amountMinor), 0) FROM RefundEntity r WHERE r.paymentId = :paymentId AND r.status IN ('PENDING', 'COMPLETED')")
    long sumPendingAndCompletedByPayment(@Param("paymentId") UUID paymentId);

    @Query("SELECT COALESCE(SUM(r.amountMinor), 0) FROM RefundEntity r WHERE r.paymentId = :paymentId AND r.status = 'COMPLETED'")
    long sumCompletedByPayment(@Param("paymentId") UUID paymentId);

    @Query("SELECT COUNT(r) FROM RefundEntity r WHERE r.paymentId = :paymentId AND r.status = 'PENDING'")
    long countPendingByPayment(@Param("paymentId") UUID paymentId);

    java.util.List<RefundEntity> findByStatus(String status);
}
