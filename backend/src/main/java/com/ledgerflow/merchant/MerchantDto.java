package com.ledgerflow.merchant;

import java.time.Instant;
import java.util.UUID;

public record MerchantDto(
        UUID id,
        String name,
        int feeBps,
        String currency,
        String status,
        Instant createdAt
) {
}
