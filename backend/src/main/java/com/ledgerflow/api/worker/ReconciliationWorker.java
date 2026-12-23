package com.ledgerflow.api.worker;

import com.ledgerflow.ledger.LedgerReconciliationService;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.refund.RefundService;
import com.ledgerflow.refund.SettlementService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReconciliationWorker {

    private final PaymentService paymentService;
    private final RefundService refundService;
    private final SettlementService settlementService;
    private final LedgerReconciliationService ledgerReconciliationService;
    private final boolean enabled;

    public ReconciliationWorker(PaymentService paymentService,
                                RefundService refundService,
                                SettlementService settlementService,
                                LedgerReconciliationService ledgerReconciliationService,
                                @Value("${ledgerflow.runtime:api}") String runtime,
                                @Value("${ledgerflow.workers:}") String workers) {
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.settlementService = settlementService;
        this.ledgerReconciliationService = ledgerReconciliationService;
        this.enabled = "worker".equalsIgnoreCase(runtime) && workers.contains("reconciliation");
    }

    @Scheduled(fixedDelay = 5000)
    public void runReconciliationCycle() {
        if (!enabled) {
            return;
        }
        paymentService.reconcileUnknownAttempts();
        refundService.reconcilePendingRefunds();
        paymentService.expireAuthorizations();
        ledgerReconciliationService.reconcile();
    }

    @Scheduled(fixedDelay = 30000)
    public void runSettlementCycle() {
        if (!enabled) {
            return;
        }
        settlementService.runBatchSettlement();
    }
}
