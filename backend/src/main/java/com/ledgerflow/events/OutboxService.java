package com.ledgerflow.events;

import com.ledgerflow.events.internal.OutboxEventEntity;
import com.ledgerflow.events.internal.OutboxEventRepository;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class OutboxService {

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public OutboxService(OutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public UUID enqueue(UUID paymentId, String eventType, UUID correlationId, Map<String, Object> payloadMap) {
        long nextSeq = repository.findMaxSequenceByPaymentId(paymentId) + 1;
        UUID eventId = UuidGenerator.nextV7();
        String json;
        try {
            json = objectMapper.writeValueAsString(payloadMap);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
        OutboxEventEntity entity = new OutboxEventEntity(
                UuidGenerator.nextV7(),
                eventId,
                paymentId,
                nextSeq,
                eventType,
                1,
                correlationId != null ? correlationId : UuidGenerator.nextV7(),
                json,
                "PENDING",
                Instant.now()
        );
        repository.save(entity);
        return eventId;
    }

    @Transactional(readOnly = true)
    public long pendingCount() {
        return repository.countByPublishStatus("PENDING");
    }

    @Transactional(readOnly = true)
    public long failedCount() {
        return repository.countByPublishStatus("FAILED");
    }
}
