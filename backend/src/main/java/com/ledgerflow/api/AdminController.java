package com.ledgerflow.api;

import com.ledgerflow.admin.FailureInjectionService;
import com.ledgerflow.auth.*;
import com.ledgerflow.merchant.MerchantDto;
import com.ledgerflow.merchant.MerchantService;
import com.ledgerflow.payment.MockProviderClient;
import com.ledgerflow.refund.SettlementService;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    public record PatchAdminMerchantRequest(String name, Integer fee_bps, String status) {}
    public record ProviderSettingsRequest(String default_mode) {}
    public record FailureToggleRequest(boolean enabled) {}

    private final MerchantService merchantService;
    private final AuthService authService;
    private final AuditService auditService;
    private final MockProviderClient providerClient;
    private final FailureInjectionService failureInjectionService;
    private final SettlementService settlementService;

    public AdminController(MerchantService merchantService,
                           AuthService authService,
                           AuditService auditService,
                           MockProviderClient providerClient,
                           FailureInjectionService failureInjectionService,
                           SettlementService settlementService) {
        this.merchantService = merchantService;
        this.authService = authService;
        this.auditService = auditService;
        this.providerClient = providerClient;
        this.failureInjectionService = failureInjectionService;
        this.settlementService = settlementService;
    }

    @GetMapping("/merchants")
    public ResponseEntity<Map<String, Object>> listMerchants(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        requireAdminOrSupport();
        Page<MerchantDto> res = merchantService.listAll(PageRequest.of(page, Math.min(size, 100)));
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @PatchMapping("/merchants/{id}")
    public ResponseEntity<MerchantDto> patchMerchant(@PathVariable UUID id,
                                                     @RequestBody PatchAdminMerchantRequest req) {
        AuthPrincipal p = requireAdmin();
        MerchantDto updated = merchantService.updateAdmin(id, req.name(), req.fee_bps(), req.status());
        auditService.record(p.userId(), null, Role.ADMIN.name(), "ADMIN_MERCHANT_UPDATED",
                "MERCHANT", id, id, null, null, Map.of("status", updated.status(), "fee_bps", updated.feeBps()));
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/users")
    public ResponseEntity<Map<String, Object>> listUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 100));
        Page<UserDto> res = switch (p.role()) {
            case ADMIN -> authService.listUsers(null, pageable);
            case MERCHANT -> authService.listUsers(p.merchantId(), pageable);
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "USER", null, null, null, null, Map.of());
                yield authService.listUsers(null, pageable);
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @GetMapping("/provider-settings")
    public ResponseEntity<Map<String, Object>> getProviderSettings() {
        requireAdmin();
        return ResponseEntity.ok(Map.of(
                "default_mode", providerClient.getDefaultMode(),
                "failures_enabled", failureInjectionService.isEnabled(),
                "active_scenarios", failureInjectionService.listScenarios()
        ));
    }

    @PutMapping("/provider-settings")
    public ResponseEntity<Map<String, Object>> updateProviderSettings(@RequestBody ProviderSettingsRequest req) {
        requireAdmin();
        providerClient.setDefaultMode(req.default_mode());
        return ResponseEntity.ok(Map.of("default_mode", providerClient.getDefaultMode()));
    }

    @PostMapping("/failures/{scenario}")
    public ResponseEntity<Map<String, Object>> toggleFailure(@PathVariable String scenario,
                                                             @RequestBody FailureToggleRequest req) {
        AuthPrincipal p = requireAdmin();
        failureInjectionService.setScenario(scenario, req.enabled());
        if ("provider_timeout".equals(scenario)) {
            providerClient.setForceTimeout(req.enabled());
        } else if ("provider_unavailable".equals(scenario)) {
            providerClient.setForceUnavailable(req.enabled());
        }
        auditService.record(p.userId(), null, Role.ADMIN.name(), "FAILURE_INJECTION_TOGGLED",
                "FAILURE_SCENARIO", null, null, null, null,
                Map.of("scenario", scenario, "enabled", req.enabled()));
        return ResponseEntity.ok(Map.of("scenario", scenario, "enabled", req.enabled()));
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<Map<String, Object>> listAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 100));
        Page<AuditLogDto> res = switch (p.role()) {
            case ADMIN, SUPPORT -> auditService.listAll(pageable);
            case MERCHANT -> auditService.listForMerchant(p.merchantId(), pageable);
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @PostMapping("/settlements/run")
    public ResponseEntity<SettlementService.SettlementRunResult> runSettlement() {
        requireAdmin();
        return ResponseEntity.ok(settlementService.runBatchSettlement());
    }

    private AuthPrincipal requireAdmin() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.ADMIN) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "ADMIN role required", false);
        }
        return p;
    }

    private void requireAdminOrSupport() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.ADMIN && p.role() != Role.SUPPORT) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "ADMIN or SUPPORT role required", false);
        }
    }
}
