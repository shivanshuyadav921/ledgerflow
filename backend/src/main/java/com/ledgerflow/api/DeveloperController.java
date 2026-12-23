package com.ledgerflow.api;

import com.ledgerflow.auth.*;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.webhook.WebhookEndpointDto;
import com.ledgerflow.webhook.WebhookEndpointDto.Created;
import com.ledgerflow.webhook.WebhookEndpointDto.DeliveryDto;
import com.ledgerflow.webhook.WebhookService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DeveloperController {

    public record CreateApiKeyRequest(String name) {}
    public record CreateWebhookRequest(String url, List<String> event_types) {}

    private final ApiKeyService apiKeyService;
    private final WebhookService webhookService;
    private final AuditService auditService;

    public DeveloperController(ApiKeyService apiKeyService,
                               WebhookService webhookService,
                               AuditService auditService) {
        this.apiKeyService = apiKeyService;
        this.webhookService = webhookService;
        this.auditService = auditService;
    }

    @PostMapping("/api-keys")
    public ResponseEntity<ApiKeyCreatedDto> createApiKey(@RequestBody CreateApiKeyRequest req) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(apiKeyService.create(p.merchantId(), p.userId(), req.name()));
    }

    @GetMapping("/api-keys")
    public ResponseEntity<List<ApiKeyDto>> listApiKeys() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(apiKeyService.listForMerchant(p.merchantId()));
            case ADMIN -> ResponseEntity.ok(apiKeyService.listAll());
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "API_KEY", null, null, null, null, Map.of());
                yield ResponseEntity.ok(apiKeyService.listAll());
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
    }

    @PostMapping("/api-keys/{id}/revoke")
    public ResponseEntity<Void> revokeApiKey(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() == Role.MERCHANT) {
            apiKeyService.revoke(id, p.merchantId(), p.userId(), p.role());
        } else if (p.role() == Role.ADMIN) {
            apiKeyService.revoke(id, null, p.userId(), p.role());
        } else {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/webhook-endpoints")
    public ResponseEntity<Created> createWebhook(@RequestBody CreateWebhookRequest req) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(webhookService.registerEndpoint(p.merchantId(), req.url(), req.event_types()));
    }

    @GetMapping("/webhook-endpoints")
    public ResponseEntity<List<WebhookEndpointDto>> listWebhooks() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(webhookService.listEndpoints(p.merchantId(), true));
            case ADMIN -> ResponseEntity.ok(webhookService.listEndpoints(null, false));
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "WEBHOOK_ENDPOINT", null, null, null, null, Map.of());
                yield ResponseEntity.ok(webhookService.listEndpoints(null, false));
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
    }

    @GetMapping("/webhook-endpoints/{id}")
    public ResponseEntity<WebhookEndpointDto> getWebhook(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(webhookService.getEndpoint(id, p.merchantId(), true));
            case ADMIN -> ResponseEntity.ok(webhookService.getEndpoint(id, null, false));
            case SUPPORT -> {
                WebhookEndpointDto dto = webhookService.getEndpoint(id, null, false);
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                        "WEBHOOK_ENDPOINT", id, dto.merchantId(), null, null, Map.of());
                yield ResponseEntity.ok(dto);
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
    }

    @PostMapping("/webhook-endpoints/{id}/rotate-secret")
    public ResponseEntity<Created> rotateSecret(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        Created rotated = webhookService.rotateSecret(id, p.merchantId());
        auditService.record(p.userId(), null, Role.MERCHANT.name(), "WEBHOOK_SECRET_ROTATED",
                "WEBHOOK_ENDPOINT", id, p.merchantId(), null, null, Map.of());
        return ResponseEntity.ok(rotated);
    }

    @GetMapping("/webhook-endpoints/{id}/deliveries")
    public ResponseEntity<Map<String, Object>> listDeliveries(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        UUID merchantScope = switch (p.role()) {
            case MERCHANT -> p.merchantId();
            case ADMIN, SUPPORT -> null;
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
        Page<DeliveryDto> res = webhookService.listDeliveries(id, merchantScope, PageRequest.of(page, Math.min(size, 100)));
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @PostMapping("/webhook-deliveries/{id}/retry")
    public ResponseEntity<DeliveryDto> retryDelivery(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() == Role.MERCHANT) {
            return ResponseEntity.ok(webhookService.manualRetry(id, p.merchantId()));
        } else if (p.role() == Role.ADMIN) {
            return ResponseEntity.ok(webhookService.manualRetry(id, null));
        }
        throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
    }
}
