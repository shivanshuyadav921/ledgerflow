package com.ledgerflow.payment.internal;

import com.ledgerflow.payment.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByIdAndMerchantId(UUID id, UUID merchantId);

    Optional<PaymentEntity> findByIdAndCustomerId(UUID id, UUID customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PaymentEntity p WHERE p.id = :id")
    Optional<PaymentEntity> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PaymentEntity p WHERE p.id = :id AND p.merchantId = :merchantId")
    Optional<PaymentEntity> findByIdAndMerchantIdForUpdate(@Param("id") UUID id, @Param("merchantId") UUID merchantId);

    Page<PaymentEntity> findByMerchantId(UUID merchantId, Pageable pageable);

    Page<PaymentEntity> findByMerchantIdAndStatus(UUID merchantId, PaymentStatus status, Pageable pageable);

    Page<PaymentEntity> findByCustomerId(UUID customerId, Pageable pageable);

    Page<PaymentEntity> findByStatus(PaymentStatus status, Pageable pageable);

    @Query("SELECT p FROM PaymentEntity p WHERE p.status = 'AUTHORIZED' AND p.authorizationExpiresAt < :now")
    List<PaymentEntity> findExpiredAuthorizations(@Param("now") Instant now);

    @Query("SELECT p FROM PaymentEntity p WHERE p.settledAt IS NULL AND p.capturedAmountMinor IS NOT NULL AND p.capturedAmountMinor > 0")
    List<PaymentEntity> findUnsettledCaptured();
}
