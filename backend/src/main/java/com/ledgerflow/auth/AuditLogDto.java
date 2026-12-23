package com.ledgerflow.auth;

import java.time.Instant;
import java.util.UUID;

public record AuditLogDto(
        UUID id,
        UUID actorUserId,
        UUID actorApiKeyId,
        String role,
        String action,
        String resourceType,
        UUID resourceId,
        UUID merchantId,
        String ip,
        Instant createdAt
) {
}
