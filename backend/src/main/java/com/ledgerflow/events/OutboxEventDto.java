package com.ledgerflow.events;

import java.time.Instant;
import java.util.UUID;

public record OutboxEventDto(
        UUID id,
        UUID eventId,
        UUID paymentId,
        long sequence,
        String eventType,
        int schemaVersion,
        UUID correlationId,
        String payload,
        String publishStatus,
        Instant publishedAt,
        int attemptCount,
        Instant createdAt
) {
}
