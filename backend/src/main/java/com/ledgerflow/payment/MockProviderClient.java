package com.ledgerflow.payment;

import com.ledgerflow.shared.UuidGenerator;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class MockProviderClient {

    public enum OutcomeStatus {
        SUCCEEDED, DECLINED, FAILED, UNKNOWN
    }

    public record ProviderResponse(
            OutcomeStatus status,
            String providerReference,
            String errorCode,
            String message
    ) {}

    public record ProviderStatusQuery(
            boolean processed,
            OutcomeStatus outcome,
            String providerReference
    ) {}

    private final Map<String, ProviderResponse> idempotencyStore = new ConcurrentHashMap<>();
    private final Map<String, ProviderStatusQuery> referenceStore = new ConcurrentHashMap<>();
    private final AtomicReference<String> defaultMode = new AtomicReference<>("success");
    private final AtomicBoolean forceTimeout = new AtomicBoolean(false);
    private final AtomicBoolean forceUnavailable = new AtomicBoolean(false);
    private final Counter timeoutCounter;

    public MockProviderClient(@Value("${ledgerflow.provider.default-mode:success}") String initialMode,
                              MeterRegistry meterRegistry) {
        this.defaultMode.set(initialMode);
        this.timeoutCounter = meterRegistry.counter("ledgerflow.provider.timeouts");
    }

    public String getDefaultMode() {
        return defaultMode.get();
    }

    public void setDefaultMode(String mode) {
        this.defaultMode.set(mode != null ? mode : "success");
    }

    public void setForceTimeout(boolean enabled) {
        this.forceTimeout.set(enabled);
    }

    public void setForceUnavailable(boolean enabled) {
        this.forceUnavailable.set(enabled);
    }

    public ProviderResponse authorize(long amountMinor, String idempotencyKey, String modeOverride) {
        return execute("auth", idempotencyKey, modeOverride);
    }

    public ProviderResponse capture(String providerReference, String idempotencyKey, String modeOverride) {
        return execute("cap", idempotencyKey, modeOverride);
    }

    public ProviderResponse refund(String providerReference, long amountMinor, String idempotencyKey, String modeOverride) {
        return execute("ref", idempotencyKey, modeOverride);
    }

    public ProviderStatusQuery queryStatus(String providerReference) {
        if (providerReference == null) {
            return new ProviderStatusQuery(false, OutcomeStatus.FAILED, null);
        }
        return referenceStore.getOrDefault(providerReference,
                new ProviderStatusQuery(false, OutcomeStatus.FAILED, providerReference));
    }

    private ProviderResponse execute(String prefix, String idempotencyKey, String modeOverride) {
        ProviderResponse cached = idempotencyStore.get(idempotencyKey);
        if (cached != null) {
            return cached;
        }
        String mode = resolveMode(modeOverride);
        String ref = "prov_" + prefix + "_" + UuidGenerator.nextV7().toString().replace("-", "").substring(0, 16);

        ProviderResponse response = switch (mode) {
            case "decline" -> {
                referenceStore.put(ref, new ProviderStatusQuery(true, OutcomeStatus.DECLINED, ref));
                yield new ProviderResponse(OutcomeStatus.DECLINED, ref, "CARD_DECLINED", "Mock provider declined");
            }
            case "timeout_processed" -> {
                timeoutCounter.increment();
                referenceStore.put(ref, new ProviderStatusQuery(true, OutcomeStatus.SUCCEEDED, ref));
                yield new ProviderResponse(OutcomeStatus.UNKNOWN, ref, "PROVIDER_TIMEOUT", "Simulated timeout (processed)");
            }
            case "timeout_not_processed" -> {
                timeoutCounter.increment();
                referenceStore.put(ref, new ProviderStatusQuery(false, OutcomeStatus.FAILED, ref));
                yield new ProviderResponse(OutcomeStatus.UNKNOWN, ref, "PROVIDER_TIMEOUT", "Simulated timeout (not processed)");
            }
            case "temp_error", "unavailable" -> {
                referenceStore.put(ref, new ProviderStatusQuery(false, OutcomeStatus.FAILED, ref));
                yield new ProviderResponse(OutcomeStatus.FAILED, ref, "PROVIDER_UNAVAILABLE", "Mock provider unavailable");
            }
            case "delayed" -> {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                referenceStore.put(ref, new ProviderStatusQuery(true, OutcomeStatus.SUCCEEDED, ref));
                yield new ProviderResponse(OutcomeStatus.SUCCEEDED, ref, null, "OK (delayed)");
            }
            default -> {
                referenceStore.put(ref, new ProviderStatusQuery(true, OutcomeStatus.SUCCEEDED, ref));
                yield new ProviderResponse(OutcomeStatus.SUCCEEDED, ref, null, "OK");
            }
        };

        idempotencyStore.putIfAbsent(idempotencyKey, response);
        return idempotencyStore.get(idempotencyKey);
    }

    private String resolveMode(String override) {
        if (forceUnavailable.get()) {
            return "unavailable";
        }
        if (forceTimeout.get()) {
            return "timeout_processed";
        }
        if (override != null && !override.isBlank()) {
            return override.trim().toLowerCase();
        }
        return defaultMode.get();
    }
}
