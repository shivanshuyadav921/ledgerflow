package com.ledgerflow.payment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentDto(
        UUID id,
        UUID merchantId,
        UUID customerId,
        UUID orderId,
        long amountMinor,
        Long authorizedAmountMinor,
        Long capturedAmountMinor,
        String currency,
        PaymentStatus status,
        String captureMethod,
        Instant settledAt,
        Instant authorizationExpiresAt,
        String cancelledReason,
        Instant createdAt,
        List<AttemptDto> attempts,
        List<StateHistoryDto> stateHistory
) {
    public record AttemptDto(
            UUID id,
            String kind,
            String status,
            String providerReference,
            String errorCode,
            Instant createdAt
    ) {}

    public record StateHistoryDto(
            UUID id,
            String fromStatus,
            String toStatus,
            String reason,
            String actorType,
            Instant createdAt
    ) {}
}
