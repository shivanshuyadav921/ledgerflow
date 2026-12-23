package com.ledgerflow.api;

import com.ledgerflow.auth.AuditService;
import com.ledgerflow.auth.AuthPrincipal;
import com.ledgerflow.auth.Role;
import com.ledgerflow.auth.SecurityUtils;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.refund.RefundDto;
import com.ledgerflow.refund.RefundService;
import com.ledgerflow.refund.RefundService.CreateRefundOutcome;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class RefundController {

    public record CreateRefundRequest(long amount_minor, String currency) {}

    private final RefundService refundService;
    private final PaymentService paymentService;
    private final AuditService auditService;

    public RefundController(RefundService refundService,
                            PaymentService paymentService,
                            AuditService auditService) {
        this.refundService = refundService;
        this.paymentService = paymentService;
        this.auditService = auditService;
    }

    @PostMapping("/payments/{paymentId}/refunds")
    public ResponseEntity<?> create(
            @PathVariable UUID paymentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Ledgerflow-Provider-Mode", required = false) String providerMode,
            @RequestBody CreateRefundRequest req,
            HttpServletRequest httpReq) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        CreateRefundOutcome outcome = refundService.createRefund(
                p.merchantId(), paymentId, req.amount_minor(),
                req.currency() != null ? req.currency() : "INR",
                idempotencyKey, httpReq.getRequestURI(),
                p.isCookieAuth() ? "USER" : "API_KEY", providerMode);
        if (outcome.rawReplayBody() != null) {
            return ResponseEntity.status(outcome.httpStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(outcome.rawReplayBody());
        }
        return ResponseEntity.status(outcome.httpStatus()).body(outcome.refund());
    }

    @GetMapping("/refunds")
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<RefundDto> res = switch (p.role()) {
            case MERCHANT -> refundService.listRefunds(p.merchantId(), pageable);
            case ADMIN -> refundService.listRefunds(null, pageable);
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "REFUND", null, null, null, null, Map.of());
                yield refundService.listRefunds(null, pageable);
            }
            case CUSTOMER -> {
                // Filter to refunds belonging to this customer's payments
                var all = refundService.listRefunds(null, pageable);
                var filtered = all.getContent().stream()
                        .filter(r -> {
                            try {
                                paymentService.getPayment(r.paymentId(), null, p.customerId());
                                return true;
                            } catch (Exception e) {
                                return false;
                            }
                        }).toList();
                yield new org.springframework.data.domain.PageImpl<>(filtered, pageable, filtered.size());
            }
        };
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @GetMapping("/refunds/{id}")
    public ResponseEntity<RefundDto> getOne(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(refundService.getRefund(id, p.merchantId()));
            case ADMIN -> ResponseEntity.ok(refundService.getRefund(id, null));
            case SUPPORT -> {
                RefundDto dto = refundService.getRefund(id, null);
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                        "REFUND", id, dto.merchantId(), null, null, Map.of());
                yield ResponseEntity.ok(dto);
            }
            case CUSTOMER -> {
                RefundDto dto = refundService.getRefund(id, null);
                paymentService.getPayment(dto.paymentId(), null, p.customerId());
                yield ResponseEntity.ok(dto);
            }
        };
    }
}
