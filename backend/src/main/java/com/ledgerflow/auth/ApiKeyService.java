package com.ledgerflow.auth;

import com.ledgerflow.auth.internal.ApiKeyEntity;
import com.ledgerflow.auth.internal.ApiKeyRepository;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ApiKeyService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final ApiKeyRepository repository;
    private final AuditService auditService;

    public ApiKeyService(ApiKeyRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional
    public ApiKeyCreatedDto create(UUID merchantId, UUID actorUserId, String name) {
        if (name == null || name.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "API key name is required", false);
        }
        byte[] prefixBytes = new byte[4];
        byte[] secretBytes = new byte[24];
        RANDOM.nextBytes(prefixBytes);
        RANDOM.nextBytes(secretBytes);

        String prefix = "lf_live_" + HexFormat.of().formatHex(prefixBytes);
        String secret = HexFormat.of().formatHex(secretBytes);
        String fullToken = prefix + "." + secret;

        ApiKeyEntity saved = repository.save(new ApiKeyEntity(
                UuidGenerator.nextV7(),
                merchantId,
                prefix,
                AuthService.sha256Hex(fullToken),
                name.trim(),
                "ACTIVE",
                Instant.now()
        ));

        auditService.record(actorUserId, null, Role.MERCHANT.name(), "API_KEY_CREATED",
                "API_KEY", saved.getId(), merchantId, null, null, Map.of("prefix", prefix));
        return new ApiKeyCreatedDto(saved.getId(), prefix, fullToken, saved.getName());
    }

    @Transactional(readOnly = true)
    public List<ApiKeyDto> listForMerchant(UUID merchantId) {
        return repository.findByMerchantIdOrderByCreatedAtDesc(merchantId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<ApiKeyDto> listAll() {
        return repository.findAll().stream().map(this::toDto).toList();
    }

    @Transactional
    public void revoke(UUID id, UUID merchantIdOrNull, UUID actorUserId, Role actorRole) {
        ApiKeyEntity entity = (merchantIdOrNull != null
                ? repository.findByIdAndMerchantId(id, merchantIdOrNull)
                : repository.findById(id))
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "API key not found", false));

        if (!"REVOKED".equals(entity.getStatus())) {
            entity.setStatus("REVOKED");
            entity.setRevokedAt(Instant.now());
            repository.save(entity);
            auditService.record(actorUserId, null, actorRole.name(), "API_KEY_REVOKED",
                    "API_KEY", entity.getId(), entity.getMerchantId(), null, null,
                    Map.of("prefix", entity.getPrefix()));
        }
    }

    @Transactional
    public AuthPrincipal authenticate(String bearerToken) {
        if (bearerToken == null || !bearerToken.contains(".")) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid API key", false);
        }
        String prefix = bearerToken.substring(0, bearerToken.indexOf('.'));
        ApiKeyEntity entity = repository.findByPrefix(prefix)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid API key", false));

        if (!"ACTIVE".equals(entity.getStatus())) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "API key revoked", false);
        }
        String candidateHash = AuthService.sha256Hex(bearerToken);
        if (!MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                entity.getKeyHash().getBytes(StandardCharsets.UTF_8))) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid API key", false);
        }
        entity.setLastUsedAt(Instant.now());
        repository.save(entity);
        return new AuthPrincipal(null, entity.getId(), entity.getMerchantId(), null,
                Role.MERCHANT, "api-key:" + entity.getPrefix(), "API_KEY");
    }

    private ApiKeyDto toDto(ApiKeyEntity e) {
        return new ApiKeyDto(e.getId(), e.getMerchantId(), e.getPrefix(), e.getName(),
                e.getStatus(), e.getLastUsedAt(), e.getRevokedAt(), e.getCreatedAt());
    }
}
