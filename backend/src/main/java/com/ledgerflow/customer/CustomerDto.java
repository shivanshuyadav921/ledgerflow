package com.ledgerflow.customer;

import java.time.Instant;
import java.util.UUID;

public record CustomerDto(
        UUID id,
        UUID merchantId,
        String email,
        String name,
        Instant createdAt
) {
}
