package com.ledgerflow.webhook;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record WebhookEndpointDto(
        UUID id,
        UUID merchantId,
        String url,
        String secretLast4,
        String status,
        List<String> eventTypes,
        Instant createdAt
) {
    public record Created(
            UUID id,
            UUID merchantId,
            String url,
            String secret,
            String secretLast4,
            List<String> eventTypes,
            Instant createdAt
    ) {}

    public record DeliveryDto(
            UUID id,
            UUID endpointId,
            UUID eventId,
            int attemptNo,
            Integer responseCode,
            String status,
            Instant nextAttemptAt,
            Instant requestTimestamp,
            Instant createdAt
    ) {}
}
