package com.ledgerflow.auth.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKeyEntity, UUID> {
    Optional<ApiKeyEntity> findByPrefix(String prefix);
    Optional<ApiKeyEntity> findByIdAndMerchantId(UUID id, UUID merchantId);
    List<ApiKeyEntity> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId);
}
