package com.ledgerflow.auth;

import java.time.Instant;
import java.util.UUID;

public record ApiKeyDto(
        UUID id,
        UUID merchantId,
        String prefix,
        String name,
        String status,
        Instant lastUsedAt,
        Instant revokedAt,
        Instant createdAt
) {
}
