package com.ledgerflow.order.internal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {
    Optional<OrderEntity> findByIdAndMerchantId(UUID id, UUID merchantId);
    Page<OrderEntity> findByMerchantId(UUID merchantId, Pageable pageable);
    boolean existsByMerchantIdAndMerchantOrderRef(UUID merchantId, String merchantOrderRef);
}
