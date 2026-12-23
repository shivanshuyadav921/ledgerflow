package com.ledgerflow.api;

import com.ledgerflow.auth.AuditService;
import com.ledgerflow.auth.AuthPrincipal;
import com.ledgerflow.auth.Role;
import com.ledgerflow.auth.SecurityUtils;
import com.ledgerflow.ledger.LedgerAccountDto;
import com.ledgerflow.ledger.LedgerAccountDto.JournalDto;
import com.ledgerflow.ledger.LedgerAccountDto.ReconciliationReportDto;
import com.ledgerflow.ledger.LedgerPostingService;
import com.ledgerflow.ledger.LedgerReconciliationService;
import com.ledgerflow.ledger.SourceType;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {

    private final LedgerPostingService ledgerPostingService;
    private final LedgerReconciliationService reconciliationService;
    private final PaymentService paymentService;
    private final com.ledgerflow.refund.RefundService refundService;
    private final AuditService auditService;

    public LedgerController(LedgerPostingService ledgerPostingService,
                            LedgerReconciliationService reconciliationService,
                            PaymentService paymentService,
                            com.ledgerflow.refund.RefundService refundService,
                            AuditService auditService) {
        this.ledgerPostingService = ledgerPostingService;
        this.reconciliationService = reconciliationService;
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.auditService = auditService;
    }

    @GetMapping("/accounts")
    public ResponseEntity<List<LedgerAccountDto>> listAccounts() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(ledgerPostingService.listAccountsForMerchant(p.merchantId()));
            case ADMIN -> ResponseEntity.ok(ledgerPostingService.listAllAccounts());
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "LEDGER_ACCOUNT", null, null, null, null, Map.of());
                yield ResponseEntity.ok(ledgerPostingService.listAllAccounts());
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
    }

    @GetMapping("/accounts/{id}")
    public ResponseEntity<LedgerAccountDto> getAccount(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        LedgerAccountDto dto = ledgerPostingService.getAccount(id);
        switch (p.role()) {
            case MERCHANT -> {
                if (!p.merchantId().equals(dto.merchantId())) {
                    throw new LedgerflowException(ErrorCode.NOT_FOUND, "Ledger account not found", false);
                }
            }
            case ADMIN -> {}
            case SUPPORT -> auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                    "LEDGER_ACCOUNT", id, dto.merchantId(), null, null, Map.of());
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        }
        return ResponseEntity.ok(dto);
    }

    @GetMapping("/journals")
    public ResponseEntity<Map<String, Object>> listJournals(
            @RequestParam(required = false) SourceType source_type,
            @RequestParam(required = false) UUID source_id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() == Role.CUSTOMER) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        }
        if (p.role() == Role.MERCHANT) {
            if (source_type == SourceType.PAYMENT && source_id != null) {
                paymentService.getPayment(source_id, p.merchantId(), null);
                Page<JournalDto> res = ledgerPostingService.listJournals(
                        source_type, source_id, PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "postedAt")));
                return ResponseEntity.ok(Map.of(
                        "items", res.getContent(),
                        "page", res.getNumber(),
                        "size", res.getSize(),
                        "total", res.getTotalElements()
                ));
            }
            if (source_type == SourceType.REFUND && source_id != null) {
                refundService.getRefund(source_id, p.merchantId());
                Page<JournalDto> res = ledgerPostingService.listJournals(
                        source_type, source_id, PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "postedAt")));
                return ResponseEntity.ok(Map.of(
                        "items", res.getContent(),
                        "page", res.getNumber(),
                        "size", res.getSize(),
                        "total", res.getTotalElements()
                ));
            }
            Page<JournalDto> res = ledgerPostingService.listJournalsForMerchant(
                    p.merchantId(), PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "postedAt")));
            return ResponseEntity.ok(Map.of(
                    "items", res.getContent(),
                    "page", res.getNumber(),
                    "size", res.getSize(),
                    "total", res.getTotalElements()
            ));
        }
        if (p.role() == Role.SUPPORT) {
            auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                    "LEDGER_JOURNAL", source_id, null, null, null, Map.of());
        }
        Page<JournalDto> res = ledgerPostingService.listJournals(
                source_type, source_id, PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "postedAt")));
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @GetMapping("/journals/{id}")
    public ResponseEntity<JournalDto> getJournal(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() == Role.CUSTOMER) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        }
        if (p.role() == Role.MERCHANT) {
            return ResponseEntity.ok(ledgerPostingService.getJournalForMerchant(id, p.merchantId()));
        }
        JournalDto dto = ledgerPostingService.getJournal(id);
        if (p.role() == Role.SUPPORT) {
            auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                    "LEDGER_JOURNAL", id, null, null, null, Map.of());
        }
        return ResponseEntity.ok(dto);
    }

    @GetMapping("/reconciliation")
    public ResponseEntity<ReconciliationReportDto> reconciliation() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.ADMIN && p.role() != Role.SUPPORT) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "ADMIN or SUPPORT role required", false);
        }
        if (p.role() == Role.SUPPORT) {
            auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                    "LEDGER_RECONCILIATION", null, null, null, null, Map.of());
        }
        return ResponseEntity.ok(reconciliationService.reconcile());
    }
}
