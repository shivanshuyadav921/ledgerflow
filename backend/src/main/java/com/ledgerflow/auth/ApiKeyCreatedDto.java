package com.ledgerflow.auth;

import java.util.UUID;

public record ApiKeyCreatedDto(
        UUID id,
        String prefix,
        String token,
        String name
) {
}
