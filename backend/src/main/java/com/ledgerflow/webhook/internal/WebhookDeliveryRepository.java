package com.ledgerflow.webhook.internal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDeliveryEntity, UUID> {
    Page<WebhookDeliveryEntity> findByEndpointIdOrderByCreatedAtDesc(UUID endpointId, Pageable pageable);

    @Query("SELECT d FROM WebhookDeliveryEntity d WHERE d.status IN ('PENDING', 'FAILED') AND d.nextAttemptAt <= :now ORDER BY d.nextAttemptAt ASC")
    List<WebhookDeliveryEntity> findDueDeliveries(@Param("now") Instant now);

    boolean existsByEndpointIdAndEventIdAndStatus(UUID endpointId, UUID eventId, String status);

    long countByStatus(String status);
}
