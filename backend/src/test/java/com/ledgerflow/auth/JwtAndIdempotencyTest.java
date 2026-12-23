package com.ledgerflow.auth;

import com.ledgerflow.payment.IdempotencyService;
import com.ledgerflow.shared.LedgerflowException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtAndIdempotencyTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void jwtIssueAndVerifyAndTamperRejection() {
        JwtService jwtService = new JwtService("test-secret-256-bit-key-1234567890abcdef", 600, objectMapper);
        AuthPrincipal principal = new AuthPrincipal(
                UUID.randomUUID(), null, UUID.randomUUID(), null,
                Role.MERCHANT, "merchant@test.dev", "COOKIE");

        String token = jwtService.issueAccessToken(principal);
        AuthPrincipal verified = jwtService.verifyAccessToken(token);
        assertThat(verified.userId()).isEqualTo(principal.userId());
        assertThat(verified.merchantId()).isEqualTo(principal.merchantId());
        assertThat(verified.role()).isEqualTo(Role.MERCHANT);

        String tampered = token.substring(0, token.length() - 2) + "xx";
        assertThatThrownBy(() -> jwtService.verifyAccessToken(tampered))
                .isInstanceOf(LedgerflowException.class);
    }

    @Test
    void expiredJwtIsRejected() {
        JwtService expiredService = new JwtService("test-secret-256-bit-key-1234567890abcdef", -10, objectMapper);
        AuthPrincipal principal = new AuthPrincipal(
                UUID.randomUUID(), null, UUID.randomUUID(), null,
                Role.MERCHANT, "merchant@test.dev", "COOKIE");
        String token = expiredService.issueAccessToken(principal);
        assertThatThrownBy(() -> expiredService.verifyAccessToken(token))
                .isInstanceOf(LedgerflowException.class);
    }

    @Test
    void idempotencyCanonicalHashIsKeyOrderIndependent() {
        IdempotencyService idem = new IdempotencyService(null, null, objectMapper);
        Map<String, Object> body1 = new LinkedHashMap<>();
        body1.put("a", 1);
        body1.put("b", "two");

        Map<String, Object> body2 = new LinkedHashMap<>();
        body2.put("b", "two");
        body2.put("a", 1);

        assertThat(idem.hashRequest("/api/v1/payments", body1))
                .isEqualTo(idem.hashRequest("/api/v1/payments", body2));
        assertThat(idem.hashRequest("/api/v1/payments", body1))
                .isNotEqualTo(idem.hashRequest("/api/v1/payments", Map.of("a", 2, "b", "two")));
    }
}
