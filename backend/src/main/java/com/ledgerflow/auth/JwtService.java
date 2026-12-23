package com.ledgerflow.auth;

import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

@Service
public class JwtService {

    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_URL_DEC = Base64.getUrlDecoder();
    private static final String HEADER_JSON = B64_URL.encodeToString(
            "{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final byte[] secretKey;
    private final long accessTtlSeconds;
    private final ObjectMapper objectMapper;

    public JwtService(
            @Value("${ledgerflow.jwt.secret}") String secret,
            @Value("${ledgerflow.jwt.access-ttl-seconds:600}") long accessTtlSeconds,
            ObjectMapper objectMapper) {
        this.secretKey = secret.getBytes(StandardCharsets.UTF_8);
        this.accessTtlSeconds = accessTtlSeconds;
        this.objectMapper = objectMapper;
    }

    public String issueAccessToken(AuthPrincipal principal) {
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(accessTtlSeconds);
        Map<String, Object> claims = new java.util.LinkedHashMap<>();
        claims.put("sub", principal.userId().toString());
        claims.put("email", principal.email());
        claims.put("role", principal.role().name());
        if (principal.merchantId() != null) {
            claims.put("merchant_id", principal.merchantId().toString());
        }
        if (principal.customerId() != null) {
            claims.put("customer_id", principal.customerId().toString());
        }
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", exp.getEpochSecond());

        try {
            String payloadB64 = B64_URL.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = HEADER_JSON + "." + payloadB64;
            String sigB64 = sign(signingInput);
            return signingInput + "." + sigB64;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    public AuthPrincipal verifyAccessToken(String token) {
        if (token == null || token.isBlank()) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Missing access token", false);
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Malformed JWT", false);
        }
        String signingInput = parts[0] + "." + parts[1];
        String expectedSig = sign(signingInput);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid JWT signature", false);
        }

        try {
            byte[] payloadBytes = B64_URL_DEC.decode(parts[1]);
            Map<String, Object> claims = objectMapper.readValue(payloadBytes, new TypeReference<>() {});
            long exp = ((Number) claims.get("exp")).longValue();
            if (Instant.now().getEpochSecond() >= exp) {
                throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "JWT expired", false);
            }
            UUID userId = UUID.fromString((String) claims.get("sub"));
            String email = (String) claims.get("email");
            Role role = Role.valueOf((String) claims.get("role"));
            UUID merchantId = claims.get("merchant_id") != null
                    ? UUID.fromString((String) claims.get("merchant_id")) : null;
            UUID customerId = claims.get("customer_id") != null
                    ? UUID.fromString((String) claims.get("customer_id")) : null;
            return new AuthPrincipal(userId, null, merchantId, customerId, role, email, "COOKIE");
        } catch (LedgerflowException e) {
            throw e;
        } catch (Exception e) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid JWT claims", false);
        }
    }

    private String sign(String signingInput) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretKey, "HmacSHA256"));
            byte[] raw = mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
            return B64_URL.encodeToString(raw);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC failure", e);
        }
    }
}
