package com.ledgerflow.order;

import java.time.Instant;
import java.util.UUID;

public record OrderDto(
        UUID id,
        UUID merchantId,
        UUID customerId,
        long amountMinor,
        String currency,
        String status,
        String merchantOrderRef,
        Instant createdAt
) {
}
