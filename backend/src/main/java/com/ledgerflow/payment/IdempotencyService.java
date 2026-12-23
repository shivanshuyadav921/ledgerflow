package com.ledgerflow.payment;

import com.ledgerflow.payment.internal.IdempotencyRecordEntity;
import com.ledgerflow.payment.internal.IdempotencyRecordRepository;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

@Service
public class IdempotencyService {

    public record ClaimResult(
            boolean claimed,
            UUID recordId,
            Integer replayStatus,
            String replayBody
    ) {}

    private static final Duration POLL_TIMEOUT = Duration.ofSeconds(5);
    private static final long POLL_INTERVAL_MS = 100L;

    private final IdempotencyRecordRepository repository;
    private final TransactionTemplate requiresNewTx;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRecordRepository repository,
                              PlatformTransactionManager txManager,
                              ObjectMapper objectMapper) {
        this.repository = repository;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
    }

    public String hashRequest(String path, Object body) {
        try {
            String canonicalBody = "";
            if (body != null) {
                JsonNode node = objectMapper.valueToTree(body);
                canonicalBody = canonicalizeJson(node);
            }
            String input = path + "\n" + canonicalBody;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to hash idempotency request", e);
        }
    }

    public ClaimResult claimOrReplay(UUID merchantId, String operation, String idempotencyKey,
                                     String requestHash, Supplier<UUID> onClaimedResourceCreator) {
        validateKey(idempotencyKey);
        try {
            return requiresNewTx.execute(status -> {
                Instant now = Instant.now();
                IdempotencyRecordEntity record = new IdempotencyRecordEntity(
                        UuidGenerator.nextV7(),
                        merchantId,
                        operation,
                        idempotencyKey,
                        requestHash,
                        "IN_PROGRESS",
                        now.plus(Duration.ofHours(24)),
                        now,
                        now
                );
                repository.saveAndFlush(record);
                if (onClaimedResourceCreator != null) {
                    UUID resourceId = onClaimedResourceCreator.get();
                    record.setResourceId(resourceId);
                    repository.saveAndFlush(record);
                }
                return new ClaimResult(true, record.getId(), null, null);
            });
        } catch (DataIntegrityViolationException ex) {
            return waitForExisting(merchantId, operation, idempotencyKey, requestHash);
        }
    }

    public void complete(UUID recordId, UUID resourceId, int httpStatus, Object responseBody) {
        requiresNewTx.executeWithoutResult(status -> {
            IdempotencyRecordEntity record = repository.findById(recordId)
                    .orElseThrow(() -> new IllegalStateException("Idempotency record missing: " + recordId));
            record.setStatus("COMPLETED");
            record.setResourceId(resourceId);
            record.setResponseStatus(httpStatus);
            try {
                record.setResponseBody(responseBody != null ? objectMapper.writeValueAsString(responseBody) : null);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to serialize idempotency response", e);
            }
            repository.save(record);
        });
    }

    public void fail(UUID recordId, int httpStatus, Object errorBody) {
        requiresNewTx.executeWithoutResult(status -> {
            IdempotencyRecordEntity record = repository.findById(recordId)
                    .orElseThrow(() -> new IllegalStateException("Idempotency record missing: " + recordId));
            record.setStatus("FAILED");
            record.setResponseStatus(httpStatus);
            try {
                record.setResponseBody(errorBody != null ? objectMapper.writeValueAsString(errorBody) : null);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to serialize idempotency error", e);
            }
            repository.save(record);
        });
    }

    private ClaimResult waitForExisting(UUID merchantId, String operation, String key, String requestHash) {
        Instant deadline = Instant.now().plus(POLL_TIMEOUT);
        while (true) {
            IdempotencyRecordEntity existing = repository
                    .findByMerchantIdAndOperationAndIdempotencyKey(merchantId, operation, key)
                    .orElse(null);

            if (existing != null) {
                if (!existing.getRequestHash().equals(requestHash)) {
                    throw new LedgerflowException(
                            ErrorCode.IDEMPOTENCY_KEY_REUSE,
                            "Idempotency-Key was reused with a different request",
                            false
                    );
                }
                if ("COMPLETED".equals(existing.getStatus()) || "FAILED".equals(existing.getStatus())) {
                    int status = existing.getResponseStatus() != null ? existing.getResponseStatus() : 200;
                    // Replay returns 200 on previously 201 created, or original status
                    int replayStatus = status == 201 ? 200 : status;
                    return new ClaimResult(false, existing.getId(), replayStatus, existing.getResponseBody());
                }
            }

            if (Instant.now().isAfter(deadline)) {
                throw new LedgerflowException(
                        ErrorCode.IDEMPOTENCY_IN_PROGRESS,
                        "Request with this Idempotency-Key is still in progress",
                        true,
                        Map.of("idempotency_key", key),
                        2
                );
            }
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LedgerflowException(ErrorCode.IDEMPOTENCY_IN_PROGRESS,
                        "Interrupted while waiting for in-progress request", true, Map.of(), 2);
            }
        }
    }

    private void validateKey(String key) {
        if (key == null || key.isBlank() || key.length() < 8 || key.length() > 128) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Idempotency-Key header is required (8-128 chars)", false);
        }
    }

    private String canonicalizeJson(JsonNode node) throws Exception {
        if (node == null || node.isNull()) {
            return "null";
        }
        if (node.isObject()) {
            TreeMap<String, JsonNode> sorted = new TreeMap<>();
            node.properties().forEach(entry -> sorted.put(entry.getKey(), entry.getValue()));
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (var entry : sorted.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(objectMapper.writeValueAsString(entry.getKey()))
                  .append(':')
                  .append(canonicalizeJson(entry.getValue()));
            }
            return sb.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(canonicalizeJson(node.get(i)));
            }
            return sb.append(']').toString();
        }
        return objectMapper.writeValueAsString(node);
    }
}
