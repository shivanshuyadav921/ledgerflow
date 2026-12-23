package com.ledgerflow.api;

import com.ledgerflow.auth.AuthPrincipal;
import com.ledgerflow.auth.Role;
import com.ledgerflow.auth.SecurityUtils;
import com.ledgerflow.events.OutboxService;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.webhook.WebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/reliability")
public class ReliabilityController {

    private final OutboxService outboxService;
    private final PaymentService paymentService;
    private final WebhookService webhookService;

    public ReliabilityController(OutboxService outboxService,
                                 PaymentService paymentService,
                                 WebhookService webhookService) {
        this.outboxService = outboxService;
        this.paymentService = paymentService;
        this.webhookService = webhookService;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        requireAllowed();
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "timestamp", Instant.now()
        ));
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> metrics() {
        requireAllowed();
        return ResponseEntity.ok(Map.of(
                "outbox_pending", outboxService.pendingCount(),
                "outbox_failed", outboxService.failedCount(),
                "unknown_attempts", paymentService.countUnknownAttempts(),
                "webhook_dead_letters", webhookService.countDeadLetters(),
                "timestamp", Instant.now()
        ));
    }

    private void requireAllowed() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() == Role.CUSTOMER) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        }
    }
}
