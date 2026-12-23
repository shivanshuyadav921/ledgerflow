package com.ledgerflow.payment.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttemptEntity, UUID> {
    List<PaymentAttemptEntity> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);
    List<PaymentAttemptEntity> findByStatus(String status);
    boolean existsByPaymentIdAndStatus(UUID paymentId, String status);
    long countByStatus(String status);
}
