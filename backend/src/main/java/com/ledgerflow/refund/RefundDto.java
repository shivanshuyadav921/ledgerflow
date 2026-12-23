package com.ledgerflow.refund;

import java.time.Instant;
import java.util.UUID;

public record RefundDto(
        UUID id,
        UUID paymentId,
        UUID merchantId,
        long amountMinor,
        String currency,
        String status,
        String failureReason,
        String providerReference,
        Instant createdAt
) {
}
