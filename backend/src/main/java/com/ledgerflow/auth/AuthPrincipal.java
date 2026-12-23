package com.ledgerflow.auth;

import java.util.UUID;

public record AuthPrincipal(
        UUID userId,
        UUID apiKeyId,
        UUID merchantId,
        UUID customerId,
        Role role,
        String email,
        String authMethod
) {
    public boolean isCookieAuth() {
        return "COOKIE".equals(authMethod);
    }
}
