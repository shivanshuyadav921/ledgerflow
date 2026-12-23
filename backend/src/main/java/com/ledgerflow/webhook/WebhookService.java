package com.ledgerflow.webhook;

import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import com.ledgerflow.webhook.WebhookEndpointDto.Created;
import com.ledgerflow.webhook.WebhookEndpointDto.DeliveryDto;
import com.ledgerflow.webhook.internal.WebhookDeliveryEntity;
import com.ledgerflow.webhook.internal.WebhookDeliveryRepository;
import com.ledgerflow.webhook.internal.WebhookEndpointEntity;
import com.ledgerflow.webhook.internal.WebhookEndpointRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Service
public class WebhookService {

    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_REDIRECTS = 3;
    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final WebhookEndpointRepository endpointRepository;
    private final WebhookDeliveryRepository deliveryRepository;
    private final WebhookCryptoService cryptoService;
    private final SsrfGuard ssrfGuard;
    private final HttpClient httpClient;
    private final Counter successCounter;
    private final Counter retryCounter;
    private final Counter dlqCounter;

    public WebhookService(WebhookEndpointRepository endpointRepository,
                          WebhookDeliveryRepository deliveryRepository,
                          WebhookCryptoService cryptoService,
                          SsrfGuard ssrfGuard,
                          MeterRegistry meterRegistry) {
        this.endpointRepository = endpointRepository;
        this.deliveryRepository = deliveryRepository;
        this.cryptoService = cryptoService;
        this.ssrfGuard = ssrfGuard;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.successCounter = meterRegistry.counter("ledgerflow.webhooks.succeeded");
        this.retryCounter = meterRegistry.counter("ledgerflow.webhooks.retries");
        this.dlqCounter = meterRegistry.counter("ledgerflow.webhooks.dead_letters");
    }

    @Transactional
    public Created registerEndpoint(UUID merchantId, String url, List<String> eventTypes) {
        URI validated = ssrfGuard.validateUrl(url);
        if (eventTypes == null || eventTypes.isEmpty()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "At least one event_type is required", false);
        }
        String secret = cryptoService.generateSecret();
        byte[] ciphertext = cryptoService.encrypt(secret);
        String last4 = secret.substring(secret.length() - 4);
        Instant now = Instant.now();

        WebhookEndpointEntity saved = endpointRepository.save(new WebhookEndpointEntity(
                UuidGenerator.nextV7(),
                merchantId,
                validated.toString(),
                ciphertext,
                "v1",
                last4,
                "ACTIVE",
                eventTypes.toArray(String[]::new),
                now
        ));
        return new Created(saved.getId(), saved.getMerchantId(), saved.getUrl(),
                secret, last4, Arrays.asList(saved.getEventTypes()), saved.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpointDto> listEndpoints(UUID merchantIdOrNull, boolean includeHint) {
        List<WebhookEndpointEntity> list = merchantIdOrNull != null
                ? endpointRepository.findByMerchantIdOrderByCreatedAtDesc(merchantIdOrNull)
                : endpointRepository.findAll();
        return list.stream().map(e -> toDto(e, includeHint)).toList();
    }

    @Transactional(readOnly = true)
    public WebhookEndpointDto getEndpoint(UUID id, UUID merchantIdOrNull, boolean includeHint) {
        WebhookEndpointEntity entity = (merchantIdOrNull != null
                ? endpointRepository.findByIdAndMerchantId(id, merchantIdOrNull)
                : endpointRepository.findById(id))
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Webhook endpoint not found", false));
        return toDto(entity, includeHint);
    }

    @Transactional
    public Created rotateSecret(UUID id, UUID merchantId) {
        WebhookEndpointEntity entity = endpointRepository.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Webhook endpoint not found", false));
        String secret = cryptoService.generateSecret();
        entity.setSecretCiphertext(cryptoService.encrypt(secret));
        entity.setSecretLast4(secret.substring(secret.length() - 4));
        endpointRepository.save(entity);
        return new Created(entity.getId(), entity.getMerchantId(), entity.getUrl(),
                secret, entity.getSecretLast4(), Arrays.asList(entity.getEventTypes()), entity.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public Page<DeliveryDto> listDeliveries(UUID endpointId, UUID merchantIdOrNull, Pageable pageable) {
        getEndpoint(endpointId, merchantIdOrNull, false);
        return deliveryRepository.findByEndpointIdOrderByCreatedAtDesc(endpointId, pageable).map(this::toDeliveryDto);
    }

    @Transactional
    public void enqueueDeliveriesForEvent(UUID merchantId, UUID eventId, String eventType, String payloadJson) {
        List<WebhookEndpointEntity> endpoints = endpointRepository.findByMerchantIdAndStatus(merchantId, "ACTIVE");
        Instant now = Instant.now();
        for (WebhookEndpointEntity ep : endpoints) {
            boolean subscribed = Arrays.asList(ep.getEventTypes()).contains(eventType)
                    || Arrays.asList(ep.getEventTypes()).contains("*");
            if (!subscribed) continue;
            if (deliveryRepository.existsByEndpointIdAndEventIdAndStatus(ep.getId(), eventId, "SUCCEEDED")) {
                continue;
            }
            deliveryRepository.save(new WebhookDeliveryEntity(
                    UuidGenerator.nextV7(), ep.getId(), eventId, 1,
                    "PENDING", now, payloadJson, now
            ));
        }
    }

    @Transactional
    public DeliveryDto manualRetry(UUID deliveryId, UUID merchantIdOrNull) {
        WebhookDeliveryEntity delivery = deliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Webhook delivery not found", false));
        WebhookEndpointEntity endpoint = endpointRepository.findById(delivery.getEndpointId())
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Webhook endpoint not found", false));
        if (merchantIdOrNull != null && !endpoint.getMerchantId().equals(merchantIdOrNull)) {
            throw new LedgerflowException(ErrorCode.NOT_FOUND, "Webhook delivery not found", false);
        }
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(Instant.now());
        return toDeliveryDto(deliveryRepository.save(delivery));
    }

    @Transactional
    public int deliverDueBatch() {
        List<WebhookDeliveryEntity> due = deliveryRepository.findDueDeliveries(Instant.now());
        int processed = 0;
        for (WebhookDeliveryEntity delivery : due) {
            WebhookEndpointEntity ep = endpointRepository.findById(delivery.getEndpointId()).orElse(null);
            if (ep == null) continue;

            Instant ts = Instant.now();
            delivery.setRequestTimestamp(ts);
            String secret = cryptoService.decrypt(ep.getSecretCiphertext());
            String sigHeader = cryptoService.signHeader(secret, ts.getEpochSecond(), delivery.getPayload());

            int statusCode = sendWithSsrfRedirects(ep.getUrl(), delivery.getEventId(), sigHeader, delivery.getPayload());
            delivery.setResponseCode(statusCode);

            if (statusCode >= 200 && statusCode < 300) {
                delivery.setStatus("SUCCEEDED");
                successCounter.increment();
            } else {
                int nextAttempt = delivery.getAttemptNo() + 1;
                if (nextAttempt > MAX_ATTEMPTS) {
                    delivery.setStatus("DEAD_LETTER");
                    dlqCounter.increment();
                } else {
                    delivery.setAttemptNo(nextAttempt);
                    delivery.setStatus("FAILED");
                    long backoffSec = (long) Math.pow(2, nextAttempt) * 5L;
                    delivery.setNextAttemptAt(Instant.now().plusSeconds(backoffSec));
                    retryCounter.increment();
                }
            }
            deliveryRepository.save(delivery);
            processed++;
        }
        return processed;
    }

    @Transactional(readOnly = true)
    public long countDeadLetters() {
        return deliveryRepository.countByStatus("DEAD_LETTER");
    }

    private int sendWithSsrfRedirects(String targetUrl, UUID eventId, String sigHeader, String payload) {
        try {
            String currentUrl = targetUrl;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                URI uri = ssrfGuard.validateUrl(currentUrl);
                HttpRequest req = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json")
                        .header("X-Ledgerflow-Signature", sigHeader)
                        .header("X-Ledgerflow-Event-Id", eventId.toString())
                        .POST(HttpRequest.BodyPublishers.ofString(payload))
                        .build();
                HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
                int code = resp.statusCode();
                if (code >= 300 && code < 400) {
                    String location = resp.headers().firstValue("Location").orElse(null);
                    if (location == null) return code;
                    currentUrl = uri.resolve(location).toString();
                    continue;
                }
                return code;
            }
            return 310; // Too many redirects
        } catch (Exception e) {
            log.warn("Webhook delivery failed for event {}: {}", eventId, e.getMessage());
            return 0;
        }
    }

    private WebhookEndpointDto toDto(WebhookEndpointEntity e, boolean includeHint) {
        return new WebhookEndpointDto(
                e.getId(), e.getMerchantId(), e.getUrl(),
                includeHint ? e.getSecretLast4() : null,
                e.getStatus(), Arrays.asList(e.getEventTypes()), e.getCreatedAt()
        );
    }

    private DeliveryDto toDeliveryDto(WebhookDeliveryEntity d) {
        return new DeliveryDto(
                d.getId(), d.getEndpointId(), d.getEventId(), d.getAttemptNo(),
                d.getResponseCode(), d.getStatus(), d.getNextAttemptAt(),
                d.getRequestTimestamp(), d.getCreatedAt()
        );
    }
}
