package com.ledgerflow.api;

import com.ledgerflow.auth.*;
import com.ledgerflow.payment.PaymentDto;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.payment.PaymentService.CreatePaymentCommand;
import com.ledgerflow.payment.PaymentService.CreatePaymentOutcome;
import com.ledgerflow.payment.PaymentStatus;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    public record CreatePaymentRequest(
            UUID order_id,
            UUID customer_id,
            long amount_minor,
            String currency,
            String capture_method
    ) {}

    public record CancelRequest(String reason) {}

    private final PaymentService paymentService;
    private final AuditService auditService;
    private final RateLimitService rateLimitService;

    public PaymentController(PaymentService paymentService,
                             AuditService auditService,
                             RateLimitService rateLimitService) {
        this.paymentService = paymentService;
        this.auditService = auditService;
        this.rateLimitService = rateLimitService;
    }

    @PostMapping
    public ResponseEntity<?> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Ledgerflow-Provider-Mode", required = false) String providerMode,
            @RequestBody CreatePaymentRequest req,
            HttpServletRequest httpReq) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        rateLimitService.checkLimit("pay:" + p.merchantId(), 120, Duration.ofMinutes(1), false);

        UUID corrId = parseCorrId();
        CreatePaymentOutcome outcome = paymentService.createPayment(
                p.merchantId(),
                new CreatePaymentCommand(req.order_id(), req.customer_id(), req.amount_minor(),
                        req.currency() != null ? req.currency() : "INR",
                        req.capture_method() != null ? req.capture_method() : "automatic"),
                idempotencyKey,
                httpReq.getRequestURI(),
                corrId,
                p.isCookieAuth() ? "USER" : "API_KEY",
                providerMode
        );
        return toResponse(outcome);
    }

    @PostMapping("/{id}/capture")
    public ResponseEntity<?> capture(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Ledgerflow-Provider-Mode", required = false) String providerMode,
            HttpServletRequest httpReq) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        CreatePaymentOutcome outcome = paymentService.capturePayment(
                p.merchantId(), id, idempotencyKey, httpReq.getRequestURI(),
                p.isCookieAuth() ? "USER" : "API_KEY", providerMode);
        return toResponse(outcome);
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) CancelRequest req,
            HttpServletRequest httpReq) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        CreatePaymentOutcome outcome = paymentService.cancelPayment(
                p.merchantId(), id, req != null ? req.reason() : null,
                idempotencyKey, httpReq.getRequestURI(),
                p.isCookieAuth() ? "USER" : "API_KEY");
        return toResponse(outcome);
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<PaymentDto> res = switch (p.role()) {
            case MERCHANT -> paymentService.listPayments(p.merchantId(), null, status, pageable);
            case CUSTOMER -> paymentService.listPayments(null, p.customerId(), status, pageable);
            case ADMIN -> paymentService.listPayments(null, null, status, pageable);
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "PAYMENT", null, null, null, null, Map.of());
                yield paymentService.listPayments(null, null, status, pageable);
            }
        };
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PaymentDto> getOne(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(paymentService.getPayment(id, p.merchantId(), null));
            case CUSTOMER -> ResponseEntity.ok(paymentService.getPayment(id, null, p.customerId()));
            case ADMIN -> ResponseEntity.ok(paymentService.getPayment(id, null, null));
            case SUPPORT -> {
                PaymentDto dto = paymentService.getPayment(id, null, null);
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                        "PAYMENT", id, dto.merchantId(), null, null, Map.of());
                yield ResponseEntity.ok(dto);
            }
        };
    }

    private ResponseEntity<?> toResponse(CreatePaymentOutcome outcome) {
        if (outcome.rawReplayBody() != null) {
            return ResponseEntity.status(outcome.httpStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(outcome.rawReplayBody());
        }
        return ResponseEntity.status(outcome.httpStatus()).body(outcome.payment());
    }

    private UUID parseCorrId() {
        String s = MDC.get("correlation_id");
        try {
            return s != null ? UUID.fromString(s) : UUID.randomUUID();
        } catch (Exception e) {
            return UUID.randomUUID();
        }
    }
}
