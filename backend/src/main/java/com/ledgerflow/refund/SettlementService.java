package com.ledgerflow.refund;

import com.ledgerflow.ledger.*;
import com.ledgerflow.ledger.LedgerAccountDto.EntryLine;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.payment.PaymentService.PaymentSnapshot;
import com.ledgerflow.refund.internal.RefundRepository;
import com.ledgerflow.refund.internal.SettlementEntity;
import com.ledgerflow.refund.internal.SettlementRepository;
import com.ledgerflow.shared.CurrencyCode;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class SettlementService {

    public record SettlementRunResult(UUID settlementId, int paymentCount, long totalMinor) {}

    private final PaymentService paymentService;
    private final RefundRepository refundRepository;
    private final SettlementRepository settlementRepository;
    private final LedgerPostingService ledgerPostingService;

    public SettlementService(PaymentService paymentService,
                             RefundRepository refundRepository,
                             SettlementRepository settlementRepository,
                             LedgerPostingService ledgerPostingService) {
        this.paymentService = paymentService;
        this.refundRepository = refundRepository;
        this.settlementRepository = settlementRepository;
        this.ledgerPostingService = ledgerPostingService;
    }

    @Transactional
    public SettlementRunResult runBatchSettlement() {
        List<PaymentSnapshot> candidates = paymentService.findUnsettledCapturedPayments();
        if (candidates.isEmpty()) {
            return new SettlementRunResult(null, 0, 0L);
        }

        UUID settlementId = UuidGenerator.nextV7();
        Instant now = Instant.now();
        long totalMinor = 0L;
        int count = 0;

        UUID platformCash = ledgerPostingService.getPlatformAccountId(AccountCode.PLATFORM_CASH, CurrencyCode.INR);
        UUID paymentClearing = ledgerPostingService.getPlatformAccountId(AccountCode.PAYMENT_CLEARING, CurrencyCode.INR);

        // Create settlement header first so FK on payments.settlement_id is satisfied
        settlementRepository.saveAndFlush(new SettlementEntity(
                settlementId, now, 0, 0L, "COMPLETED", now
        ));

        for (PaymentSnapshot snap : candidates) {
            long captured = snap.capturedAmountMinor() != null ? snap.capturedAmountMinor() : 0L;
            long completedRefunds = refundRepository.sumCompletedByPayment(snap.id());
            long netAmount = Math.max(0L, captured - completedRefunds);

            if (netAmount > 0) {
                ledgerPostingService.postJournal(JournalType.SETTLEMENT, SourceType.PAYMENT, snap.id(), CurrencyCode.INR, List.of(
                        EntryLine.debit(platformCash, netAmount),
                        EntryLine.credit(paymentClearing, netAmount)
                ));
                totalMinor = Math.addExact(totalMinor, netAmount);
            }
            paymentService.markPaymentSettled(snap.id(), settlementId, now);
            count++;
        }

        settlementRepository.save(new SettlementEntity(
                settlementId, now, count, totalMinor, "COMPLETED", now
        ));
        return new SettlementRunResult(settlementId, count, totalMinor);
    }
}
