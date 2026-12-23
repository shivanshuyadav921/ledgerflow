package com.ledgerflow.refund;

import com.ledgerflow.events.EventTypes;
import com.ledgerflow.events.OutboxService;
import com.ledgerflow.ledger.*;
import com.ledgerflow.ledger.LedgerAccountDto.EntryLine;
import com.ledgerflow.payment.IdempotencyService;
import com.ledgerflow.payment.MockProviderClient;
import com.ledgerflow.payment.MockProviderClient.OutcomeStatus;
import com.ledgerflow.payment.MockProviderClient.ProviderResponse;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.payment.PaymentService.PaymentSnapshot;
import com.ledgerflow.refund.internal.RefundEntity;
import com.ledgerflow.refund.internal.RefundRepository;
import com.ledgerflow.shared.CurrencyCode;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class RefundService {

    public record CreateRefundOutcome(int httpStatus, RefundDto refund, String rawReplayBody) {}

    private final RefundRepository refundRepository;
    private final PaymentService paymentService;
    private final IdempotencyService idempotencyService;
    private final MockProviderClient providerClient;
    private final LedgerPostingService ledgerPostingService;
    private final OutboxService outboxService;
    private final TransactionTemplate txTemplate;

    public RefundService(RefundRepository refundRepository,
                         PaymentService paymentService,
                         IdempotencyService idempotencyService,
                         MockProviderClient providerClient,
                         LedgerPostingService ledgerPostingService,
                         OutboxService outboxService,
                         PlatformTransactionManager txManager) {
        this.refundRepository = refundRepository;
        this.paymentService = paymentService;
        this.idempotencyService = idempotencyService;
        this.providerClient = providerClient;
        this.ledgerPostingService = ledgerPostingService;
        this.outboxService = outboxService;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    public CreateRefundOutcome createRefund(UUID merchantId, UUID paymentId, long amountMinor, String currency,
                                            String idempotencyKey, String path, String actorType,
                                            String providerModeOverride) {
        if (amountMinor <= 0) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Refund amount_minor must be positive", false);
        }
        CurrencyCode.fromString(currency);
        Map<String, Object> body = Map.of("amount_minor", amountMinor, "currency", "INR");
        String requestHash = idempotencyService.hashRequest(path, body);

        IdempotencyService.ClaimResult claim = idempotencyService.claimOrReplay(
                merchantId, "POST " + path, idempotencyKey, requestHash, null);
        if (!claim.claimed()) {
            return new CreateRefundOutcome(claim.replayStatus(), null, claim.replayBody());
        }

        UUID refundId = UuidGenerator.nextV7();
        String provKey = idempotencyKey + ":refund";

        try {
            // tx1: lock payment, verify cap, insert PENDING refund, post REFUND_ACCEPTED journal
            PaymentSnapshot snapshot = txTemplate.execute(status -> {
                PaymentSnapshot snap = paymentService.lockAndValidateForRefund(paymentId, merchantId);
                long used = refundRepository.sumPendingAndCompletedByPayment(paymentId);
                long captured = snap.capturedAmountMinor() != null ? snap.capturedAmountMinor() : 0L;
                if (Math.addExact(used, amountMinor) > captured) {
                    throw new LedgerflowException(ErrorCode.REFUND_EXCEEDS_CAPTURED,
                            "Refund exceeds captured amount", false);
                }

                refundRepository.save(new RefundEntity(
                        refundId, paymentId, merchantId, amountMinor, "INR",
                        "PENDING", provKey, Instant.now()
                ));
                paymentService.enterRefundPending(paymentId, actorType);

                UUID merchantPayable = ledgerPostingService.ensureMerchantPayableAccount(merchantId, CurrencyCode.INR);
                UUID refundPayable = ledgerPostingService.getPlatformAccountId(AccountCode.REFUND_PAYABLE, CurrencyCode.INR);
                ledgerPostingService.postJournal(JournalType.REFUND_ACCEPTED, SourceType.REFUND, refundId, CurrencyCode.INR, List.of(
                        EntryLine.debit(merchantPayable, amountMinor),
                        EntryLine.credit(refundPayable, amountMinor)
                ));

                outboxService.enqueue(paymentId, EventTypes.REFUND_CREATED, snap.correlationId(),
                        Map.of("refund_id", refundId, "payment_id", paymentId,
                                "merchant_id", merchantId, "amount_minor", amountMinor));
                return snap;
            });

            // External provider I/O outside transaction
            ProviderResponse resp = providerClient.refund("pay_" + paymentId, amountMinor, provKey, providerModeOverride);

            // tx2: resolve refund & post completion or reversal journal
            RefundDto result = txTemplate.execute(status -> {
                // Re-lock payment first for consistent lock ordering
                PaymentSnapshot snap = paymentService.lockAndValidateForRefund(paymentId, merchantId);
                RefundEntity refund = refundRepository.findById(refundId).orElseThrow();
                refund.setProviderReference(resp.providerReference());

                UUID refundPayable = ledgerPostingService.getPlatformAccountId(AccountCode.REFUND_PAYABLE, CurrencyCode.INR);

                if (resp.status() == OutcomeStatus.SUCCEEDED) {
                    refund.setStatus("COMPLETED");
                    refundRepository.save(refund);

                    if (snap.settledAt() != null) {
                        UUID platformCash = ledgerPostingService.getPlatformAccountId(AccountCode.PLATFORM_CASH, CurrencyCode.INR);
                        ledgerPostingService.postJournal(JournalType.REFUND_COMPLETED_SETTLED, SourceType.REFUND, refundId, CurrencyCode.INR, List.of(
                                EntryLine.debit(refundPayable, amountMinor),
                                EntryLine.credit(platformCash, amountMinor)
                        ));
                    } else {
                        UUID paymentClearing = ledgerPostingService.getPlatformAccountId(AccountCode.PAYMENT_CLEARING, CurrencyCode.INR);
                        ledgerPostingService.postJournal(JournalType.REFUND_COMPLETED_UNSETTLED, SourceType.REFUND, refundId, CurrencyCode.INR, List.of(
                                EntryLine.debit(refundPayable, amountMinor),
                                EntryLine.credit(paymentClearing, amountMinor)
                        ));
                    }

                    long completedSum = refundRepository.sumCompletedByPayment(paymentId);
                    long pendingCount = refundRepository.countPendingByPayment(paymentId);
                    paymentService.updateStatusAfterRefundResolution(paymentId, completedSum, pendingCount, actorType);

                    outboxService.enqueue(paymentId, EventTypes.REFUND_COMPLETED, snap.correlationId(),
                            Map.of("refund_id", refundId, "payment_id", paymentId,
                                    "merchant_id", merchantId, "amount_minor", amountMinor));
                } else if (resp.status() == OutcomeStatus.DECLINED || resp.status() == OutcomeStatus.FAILED) {
                    refund.setStatus("FAILED");
                    refund.setFailureReason(resp.message());
                    refundRepository.save(refund);

                    UUID merchantPayable = ledgerPostingService.ensureMerchantPayableAccount(merchantId, CurrencyCode.INR);
                    ledgerPostingService.postJournal(JournalType.REFUND_ACCEPTED_REVERSAL, SourceType.REFUND, refundId, CurrencyCode.INR, List.of(
                            EntryLine.debit(refundPayable, amountMinor),
                            EntryLine.credit(merchantPayable, amountMinor)
                    ));

                    long completedSum = refundRepository.sumCompletedByPayment(paymentId);
                    long pendingCount = refundRepository.countPendingByPayment(paymentId);
                    paymentService.updateStatusAfterRefundResolution(paymentId, completedSum, pendingCount, actorType);
                }
                return toDto(refund);
            });

            idempotencyService.complete(claim.recordId(), refundId, 201, result);
            return new CreateRefundOutcome(201, result, null);
        } catch (LedgerflowException ex) {
            idempotencyService.fail(claim.recordId(), ex.code().httpStatus().value(),
                    Map.of("code", ex.code().name(), "message", ex.getMessage(), "retryable", ex.retryable()));
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public RefundDto getRefund(UUID id, UUID merchantIdOrNull) {
        RefundEntity entity = (merchantIdOrNull != null
                ? refundRepository.findByIdAndMerchantId(id, merchantIdOrNull)
                : refundRepository.findById(id))
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Refund not found", false));
        return toDto(entity);
    }

    @Transactional(readOnly = true)
    public Page<RefundDto> listRefunds(UUID merchantIdOrNull, Pageable pageable) {
        if (merchantIdOrNull != null) {
            return refundRepository.findByMerchantId(merchantIdOrNull, pageable).map(this::toDto);
        }
        return refundRepository.findAll(pageable).map(this::toDto);
    }

    @Transactional
    public int reconcilePendingRefunds() {
        List<RefundEntity> pending = refundRepository.findByStatus("PENDING");
        int resolved = 0;
        for (RefundEntity refund : pending) {
            if (refund.getProviderReference() == null) continue;
            var query = providerClient.queryStatus(refund.getProviderReference());
            PaymentSnapshot snap = paymentService.lockAndValidateForRefund(refund.getPaymentId(), refund.getMerchantId());
            UUID refundPayable = ledgerPostingService.getPlatformAccountId(AccountCode.REFUND_PAYABLE, CurrencyCode.INR);

            if (query.outcome() == OutcomeStatus.SUCCEEDED) {
                refund.setStatus("COMPLETED");
                refundRepository.save(refund);
                if (snap.settledAt() != null) {
                    UUID platformCash = ledgerPostingService.getPlatformAccountId(AccountCode.PLATFORM_CASH, CurrencyCode.INR);
                    ledgerPostingService.postJournal(JournalType.REFUND_COMPLETED_SETTLED, SourceType.REFUND, refund.getId(), CurrencyCode.INR, List.of(
                            EntryLine.debit(refundPayable, refund.getAmountMinor()),
                            EntryLine.credit(platformCash, refund.getAmountMinor())
                    ));
                } else {
                    UUID paymentClearing = ledgerPostingService.getPlatformAccountId(AccountCode.PAYMENT_CLEARING, CurrencyCode.INR);
                    ledgerPostingService.postJournal(JournalType.REFUND_COMPLETED_UNSETTLED, SourceType.REFUND, refund.getId(), CurrencyCode.INR, List.of(
                            EntryLine.debit(refundPayable, refund.getAmountMinor()),
                            EntryLine.credit(paymentClearing, refund.getAmountMinor())
                    ));
                }
                outboxService.enqueue(refund.getPaymentId(), EventTypes.REFUND_COMPLETED, snap.correlationId(),
                        Map.of("refund_id", refund.getId(), "payment_id", refund.getPaymentId(),
                                "merchant_id", refund.getMerchantId(), "amount_minor", refund.getAmountMinor()));
            } else {
                refund.setStatus("FAILED");
                refund.setFailureReason("Reconciled pending refund -> FAILED");
                refundRepository.save(refund);
                UUID merchantPayable = ledgerPostingService.ensureMerchantPayableAccount(refund.getMerchantId(), CurrencyCode.INR);
                ledgerPostingService.postJournal(JournalType.REFUND_ACCEPTED_REVERSAL, SourceType.REFUND, refund.getId(), CurrencyCode.INR, List.of(
                        EntryLine.debit(refundPayable, refund.getAmountMinor()),
                        EntryLine.credit(merchantPayable, refund.getAmountMinor())
                ));
            }
            long completedSum = refundRepository.sumCompletedByPayment(refund.getPaymentId());
            long pendingCount = refundRepository.countPendingByPayment(refund.getPaymentId());
            paymentService.updateStatusAfterRefundResolution(refund.getPaymentId(), completedSum, pendingCount, "WORKER");
            resolved++;
        }
        return resolved;
    }

    private RefundDto toDto(RefundEntity e) {
        return new RefundDto(e.getId(), e.getPaymentId(), e.getMerchantId(),
                e.getAmountMinor(), e.getCurrency(), e.getStatus(),
                e.getFailureReason(), e.getProviderReference(), e.getCreatedAt());
    }
}
