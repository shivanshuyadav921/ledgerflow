package com.ledgerflow.auth;

import java.time.Instant;
import java.util.UUID;

public record UserDto(
        UUID id,
        UUID merchantId,
        UUID customerId,
        String email,
        Role role,
        String status,
        Instant createdAt
) {
}
