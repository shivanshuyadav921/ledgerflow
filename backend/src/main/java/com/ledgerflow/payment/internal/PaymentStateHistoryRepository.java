package com.ledgerflow.payment.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface PaymentStateHistoryRepository extends JpaRepository<PaymentStateHistoryEntity, UUID> {
    List<PaymentStateHistoryEntity> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);
}
