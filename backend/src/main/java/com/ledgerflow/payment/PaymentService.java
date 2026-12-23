package com.ledgerflow.payment;

import com.ledgerflow.customer.CustomerService;
import com.ledgerflow.events.EventTypes;
import com.ledgerflow.events.OutboxService;
import com.ledgerflow.ledger.*;
import com.ledgerflow.ledger.LedgerAccountDto.EntryLine;
import com.ledgerflow.merchant.MerchantDto;
import com.ledgerflow.merchant.MerchantService;
import com.ledgerflow.order.OrderDto;
import com.ledgerflow.order.OrderService;
import com.ledgerflow.payment.MockProviderClient.OutcomeStatus;
import com.ledgerflow.payment.MockProviderClient.ProviderResponse;
import com.ledgerflow.payment.MockProviderClient.ProviderStatusQuery;
import com.ledgerflow.payment.PaymentDto.AttemptDto;
import com.ledgerflow.payment.PaymentDto.StateHistoryDto;
import com.ledgerflow.payment.internal.*;
import com.ledgerflow.shared.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class PaymentService {

    public record CreatePaymentCommand(
            UUID orderId,
            UUID customerId,
            long amountMinor,
            String currency,
            String captureMethod
    ) {}

    public record CreatePaymentOutcome(
            int httpStatus,
            PaymentDto payment,
            String rawReplayBody
    ) {}

    private final PaymentRepository paymentRepository;
    private final PaymentAttemptRepository attemptRepository;
    private final PaymentStateHistoryRepository historyRepository;
    private final IdempotencyService idempotencyService;
    private final MockProviderClient providerClient;
    private final LedgerPostingService ledgerPostingService;
    private final OutboxService outboxService;
    private final MerchantService merchantService;
    private final CustomerService customerService;
    private final OrderService orderService;
    private final TransactionTemplate txTemplate;
    private final long authExpiryHours;
    private final MeterRegistry meterRegistry;

    public PaymentService(PaymentRepository paymentRepository,
                          PaymentAttemptRepository attemptRepository,
                          PaymentStateHistoryRepository historyRepository,
                          IdempotencyService idempotencyService,
                          MockProviderClient providerClient,
                          LedgerPostingService ledgerPostingService,
                          OutboxService outboxService,
                          MerchantService merchantService,
                          CustomerService customerService,
                          OrderService orderService,
                          PlatformTransactionManager txManager,
                          @Value("${ledgerflow.provider.auth-expiry-hours:24}") long authExpiryHours,
                          MeterRegistry meterRegistry) {
        this.paymentRepository = paymentRepository;
        this.attemptRepository = attemptRepository;
        this.historyRepository = historyRepository;
        this.idempotencyService = idempotencyService;
        this.providerClient = providerClient;
        this.ledgerPostingService = ledgerPostingService;
        this.outboxService = outboxService;
        this.merchantService = merchantService;
        this.customerService = customerService;
        this.orderService = orderService;
        this.txTemplate = new TransactionTemplate(txManager);
        this.authExpiryHours = authExpiryHours;
        this.meterRegistry = meterRegistry;
    }

    public CreatePaymentOutcome createPayment(UUID merchantId, CreatePaymentCommand cmd,
                                              String idempotencyKey, String path,
                                              UUID correlationId, String actorType,
                                              String providerModeOverride) {
        validateCreateCommand(merchantId, cmd);
        String requestHash = idempotencyService.hashRequest(path, cmd);
        String operation = "POST " + path;

        UUID[] createdPaymentIdHolder = new UUID[1];
        IdempotencyService.ClaimResult claim = idempotencyService.claimOrReplay(
                merchantId, operation, idempotencyKey, requestHash,
                () -> {
                    UUID paymentId = UuidGenerator.nextV7();
                    Instant now = Instant.now();
                    PaymentEntity payment = new PaymentEntity(
                            paymentId, merchantId, cmd.customerId(), cmd.orderId(),
                            cmd.amountMinor(), "INR", PaymentStatus.CREATED,
                            cmd.captureMethod(), correlationId, now
                    );
                    paymentRepository.save(payment);
                    historyRepository.save(new PaymentStateHistoryEntity(
                            UuidGenerator.nextV7(), paymentId, null, PaymentStatus.CREATED.name(),
                            "Payment created", actorType, now
                    ));
                    outboxService.enqueue(paymentId, EventTypes.PAYMENT_CREATED, correlationId,
                            Map.of("payment_id", paymentId, "merchant_id", merchantId,
                                    "amount_minor", cmd.amountMinor(), "currency", "INR"));
                    createdPaymentIdHolder[0] = paymentId;
                    return paymentId;
                });

        if (!claim.claimed()) {
            return new CreatePaymentOutcome(claim.replayStatus(), null, claim.replayBody());
        }

        UUID paymentId = createdPaymentIdHolder[0];
        String authProvKey = idempotencyKey + ":authorize";

        // Mark PENDING + STARTED attempt before provider I/O
        UUID authAttemptId = txTemplate.execute(status -> {
            PaymentEntity p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
            transition(p, PaymentStatus.PENDING, "Authorizing with provider", actorType);
            PaymentAttemptEntity attempt = attemptRepository.save(new PaymentAttemptEntity(
                    UuidGenerator.nextV7(), paymentId, "AUTHORIZE", "STARTED",
                    authProvKey, "{\"amount_minor\":" + cmd.amountMinor() + "}", Instant.now()
            ));
            paymentRepository.save(p);
            return attempt.getId();
        });

        // External provider I/O outside DB transaction
        ProviderResponse authResp = providerClient.authorize(cmd.amountMinor(), authProvKey, providerModeOverride);

        ProviderResponse captureResp = null;
        UUID captureAttemptId = null;
        String capProvKey = idempotencyKey + ":capture";
        if (authResp.status() == OutcomeStatus.SUCCEEDED && "automatic".equals(cmd.captureMethod())) {
            captureAttemptId = txTemplate.execute(status -> {
                PaymentAttemptEntity capAttempt = attemptRepository.save(new PaymentAttemptEntity(
                        UuidGenerator.nextV7(), paymentId, "CAPTURE", "STARTED",
                        capProvKey, "{\"amount_minor\":" + cmd.amountMinor() + "}", Instant.now()
                ));
                return capAttempt.getId();
            });
            captureResp = providerClient.capture(authResp.providerReference(), capProvKey, providerModeOverride);
        }

        final ProviderResponse finalCapResp = captureResp;
        final UUID finalCapAttemptId = captureAttemptId;

        PaymentDto result = txTemplate.execute(status -> {
            PaymentEntity p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
            PaymentAttemptEntity authAttempt = attemptRepository.findById(authAttemptId).orElseThrow();
            authAttempt.setProviderReference(authResp.providerReference());
            authAttempt.setErrorCode(authResp.errorCode());
            authAttempt.setStatus(authResp.status().name());
            attemptRepository.save(authAttempt);

            if (authResp.status() == OutcomeStatus.UNKNOWN) {
                // Keep state PENDING (unchanged on UNKNOWN), reject conflicting ops until recon
                return toDto(p);
            }
            if (authResp.status() == OutcomeStatus.DECLINED) {
                transition(p, PaymentStatus.DECLINED, "Provider declined authorization", actorType);
                outboxService.enqueue(paymentId, EventTypes.PAYMENT_DECLINED, correlationId,
                        Map.of("payment_id", paymentId, "merchant_id", merchantId));
                paymentRepository.save(p);
                return toDto(p);
            }
            if (authResp.status() == OutcomeStatus.FAILED) {
                transition(p, PaymentStatus.FAILED, "Provider failed authorization", actorType);
                paymentRepository.save(p);
                return toDto(p);
            }

            // Authorization succeeded
            p.setAuthorizedAmountMinor(cmd.amountMinor());
            p.setAuthorizationExpiresAt(Instant.now().plus(authExpiryHours, ChronoUnit.HOURS));
            transition(p, PaymentStatus.AUTHORIZED, "Authorized by provider", actorType);
            outboxService.enqueue(paymentId, EventTypes.PAYMENT_AUTHORIZED, correlationId,
                    Map.of("payment_id", paymentId, "merchant_id", merchantId, "amount_minor", cmd.amountMinor()));

            if (finalCapResp != null && finalCapAttemptId != null) {
                PaymentAttemptEntity capAttempt = attemptRepository.findById(finalCapAttemptId).orElseThrow();
                capAttempt.setProviderReference(finalCapResp.providerReference());
                capAttempt.setErrorCode(finalCapResp.errorCode());
                capAttempt.setStatus(finalCapResp.status().name());
                attemptRepository.save(capAttempt);

                if (finalCapResp.status() == OutcomeStatus.SUCCEEDED) {
                    applyCaptureSuccess(p, actorType, correlationId);
                }
            }
            paymentRepository.save(p);
            return toDto(p);
        });

        idempotencyService.complete(claim.recordId(), paymentId, 201, result);
        meterRegistry.counter("ledgerflow.payments.created", "outcome", result.status().name()).increment();
        return new CreatePaymentOutcome(201, result, null);
    }

    public CreatePaymentOutcome capturePayment(UUID merchantId, UUID paymentId, String idempotencyKey,
                                               String path, String actorType, String providerModeOverride) {
        String requestHash = idempotencyService.hashRequest(path, null);
        IdempotencyService.ClaimResult claim = idempotencyService.claimOrReplay(
                merchantId, "POST " + path, idempotencyKey, requestHash, null);
        if (!claim.claimed()) {
            return new CreatePaymentOutcome(claim.replayStatus(), null, claim.replayBody());
        }

        // Validate under lock before provider call
        try {
            String authRef = txTemplate.execute(status -> {
                PaymentEntity p = paymentRepository.findByIdAndMerchantIdForUpdate(paymentId, merchantId)
                        .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Payment not found", false));
                ensureNoUnknownAttempt(paymentId);
                if (p.getStatus() != PaymentStatus.AUTHORIZED) {
                    throw new LedgerflowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                            "Payment must be AUTHORIZED to capture (was " + p.getStatus() + ")", false);
                }
                return attemptRepository.findByPaymentIdOrderByCreatedAtAsc(paymentId).stream()
                        .filter(a -> "AUTHORIZE".equals(a.getKind()) && "SUCCEEDED".equals(a.getStatus()))
                        .map(PaymentAttemptEntity::getProviderReference)
                        .findFirst()
                        .orElse("auth_ref_" + paymentId);
            });

            String capProvKey = idempotencyKey + ":manual_capture";
            ProviderResponse resp = providerClient.capture(authRef, capProvKey, providerModeOverride);

            PaymentDto dto = txTemplate.execute(status -> {
                PaymentEntity p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
                PaymentAttemptEntity attempt = new PaymentAttemptEntity(
                        UuidGenerator.nextV7(), paymentId, "CAPTURE", resp.status().name(),
                        capProvKey, "{\"amount_minor\":" + p.getAmountMinor() + "}", Instant.now()
                );
                attempt.setProviderReference(resp.providerReference());
                attempt.setErrorCode(resp.errorCode());
                attemptRepository.save(attempt);

                if (resp.status() == OutcomeStatus.SUCCEEDED) {
                    applyCaptureSuccess(p, actorType, p.getCorrelationId());
                    paymentRepository.save(p);
                }
                return toDto(p);
            });

            idempotencyService.complete(claim.recordId(), paymentId, 200, dto);
            return new CreatePaymentOutcome(200, dto, null);
        } catch (LedgerflowException ex) {
            idempotencyService.fail(claim.recordId(), ex.code().httpStatus().value(),
                    Map.of("code", ex.code().name(), "message", ex.getMessage(), "retryable", ex.retryable()));
            throw ex;
        }
    }

    public CreatePaymentOutcome cancelPayment(UUID merchantId, UUID paymentId, String reason,
                                              String idempotencyKey, String path, String actorType) {
        Map<String, String> body = Map.of("reason", reason != null ? reason : "merchant_cancelled");
        String requestHash = idempotencyService.hashRequest(path, body);
        IdempotencyService.ClaimResult claim = idempotencyService.claimOrReplay(
                merchantId, "POST " + path, idempotencyKey, requestHash, null);
        if (!claim.claimed()) {
            return new CreatePaymentOutcome(claim.replayStatus(), null, claim.replayBody());
        }

        try {
            PaymentDto dto = txTemplate.execute(status -> {
                PaymentEntity p = paymentRepository.findByIdAndMerchantIdForUpdate(paymentId, merchantId)
                        .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Payment not found", false));
                ensureNoUnknownAttempt(paymentId);
                if (!p.getStatus().canTransitionTo(PaymentStatus.CANCELLED)) {
                    throw new LedgerflowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                            "Cannot cancel payment in status " + p.getStatus(), false);
                }
                p.setCancelledReason(body.get("reason"));
                transition(p, PaymentStatus.CANCELLED, body.get("reason"), actorType);
                orderService.markCancelled(p.getOrderId());
                paymentRepository.save(p);
                return toDto(p);
            });

            idempotencyService.complete(claim.recordId(), paymentId, 200, dto);
            return new CreatePaymentOutcome(200, dto, null);
        } catch (LedgerflowException ex) {
            idempotencyService.fail(claim.recordId(), ex.code().httpStatus().value(),
                    Map.of("code", ex.code().name(), "message", ex.getMessage(), "retryable", ex.retryable()));
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public PaymentDto getPayment(UUID paymentId, UUID merchantIdOrNull, UUID customerIdOrNull) {
        PaymentEntity entity;
        if (merchantIdOrNull != null) {
            entity = paymentRepository.findByIdAndMerchantId(paymentId, merchantIdOrNull)
                    .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Payment not found", false));
        } else if (customerIdOrNull != null) {
            entity = paymentRepository.findByIdAndCustomerId(paymentId, customerIdOrNull)
                    .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Payment not found", false));
        } else {
            entity = paymentRepository.findById(paymentId)
                    .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Payment not found", false));
        }
        return toDto(entity);
    }

    @Transactional(readOnly = true)
    public Page<PaymentDto> listPayments(UUID merchantIdOrNull, UUID customerIdOrNull,
                                         PaymentStatus statusFilter, Pageable pageable) {
        Page<PaymentEntity> page;
        if (customerIdOrNull != null) {
            page = paymentRepository.findByCustomerId(customerIdOrNull, pageable);
        } else if (merchantIdOrNull != null && statusFilter != null) {
            page = paymentRepository.findByMerchantIdAndStatus(merchantIdOrNull, statusFilter, pageable);
        } else if (merchantIdOrNull != null) {
            page = paymentRepository.findByMerchantId(merchantIdOrNull, pageable);
        } else if (statusFilter != null) {
            page = paymentRepository.findByStatus(statusFilter, pageable);
        } else {
            page = paymentRepository.findAll(pageable);
        }
        return page.map(this::toDto);
    }

    @Transactional
    public int reconcileUnknownAttempts() {
        List<PaymentAttemptEntity> unknowns = attemptRepository.findByStatus("UNKNOWN");
        int resolved = 0;
        for (PaymentAttemptEntity attempt : unknowns) {
            ProviderStatusQuery query = providerClient.queryStatus(attempt.getProviderReference());
            PaymentEntity p = paymentRepository.findByIdForUpdate(attempt.getPaymentId()).orElse(null);
            if (p == null) continue;

            attempt.setStatus(query.outcome().name());
            attemptRepository.save(attempt);

            if ("AUTHORIZE".equals(attempt.getKind()) && p.getStatus() == PaymentStatus.PENDING) {
                if (query.outcome() == OutcomeStatus.SUCCEEDED) {
                    p.setAuthorizedAmountMinor(p.getAmountMinor());
                    p.setAuthorizationExpiresAt(Instant.now().plus(authExpiryHours, ChronoUnit.HOURS));
                    transition(p, PaymentStatus.AUTHORIZED, "Reconciled UNKNOWN authorize -> SUCCEEDED", "WORKER");
                    outboxService.enqueue(p.getId(), EventTypes.PAYMENT_AUTHORIZED, p.getCorrelationId(),
                            Map.of("payment_id", p.getId(), "merchant_id", p.getMerchantId()));
                    if ("automatic".equals(p.getCaptureMethod())) {
                        applyCaptureSuccess(p, "WORKER", p.getCorrelationId());
                    }
                } else {
                    transition(p, PaymentStatus.FAILED, "Reconciled UNKNOWN authorize -> FAILED", "WORKER");
                }
                paymentRepository.save(p);
                resolved++;
            } else if ("CAPTURE".equals(attempt.getKind()) && p.getStatus() == PaymentStatus.AUTHORIZED) {
                if (query.outcome() == OutcomeStatus.SUCCEEDED) {
                    applyCaptureSuccess(p, "WORKER", p.getCorrelationId());
                    paymentRepository.save(p);
                }
                resolved++;
            }
        }
        return resolved;
    }

    @Transactional
    public int expireAuthorizations() {
        List<PaymentEntity> expired = paymentRepository.findExpiredAuthorizations(Instant.now());
        int count = 0;
        for (PaymentEntity p : expired) {
            PaymentEntity locked = paymentRepository.findByIdForUpdate(p.getId()).orElseThrow();
            if (locked.getStatus() == PaymentStatus.AUTHORIZED) {
                locked.setCancelledReason("AUTHORIZATION_EXPIRED");
                transition(locked, PaymentStatus.CANCELLED, "AUTHORIZATION_EXPIRED", "WORKER");
                orderService.markCancelled(locked.getOrderId());
                paymentRepository.save(locked);
                count++;
            }
        }
        return count;
    }

    // --- Methods used by Refund and Settlement modules ---

    public record PaymentSnapshot(
            UUID id, UUID merchantId, UUID customerId, long amountMinor,
            Long capturedAmountMinor, String currency, PaymentStatus status,
            Instant settledAt, UUID correlationId
    ) {}

    @Transactional
    public PaymentSnapshot lockAndValidateForRefund(UUID paymentId, UUID merchantId) {
        PaymentEntity p = paymentRepository.findByIdAndMerchantIdForUpdate(paymentId, merchantId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Payment not found", false));
        ensureNoUnknownAttempt(paymentId);
        if (p.getStatus() != PaymentStatus.CAPTURED
                && p.getStatus() != PaymentStatus.SETTLED
                && p.getStatus() != PaymentStatus.PARTIALLY_REFUNDED
                && p.getStatus() != PaymentStatus.REFUND_PENDING) {
            throw new LedgerflowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Payment cannot be refunded in status " + p.getStatus(), false);
        }
        return toSnapshot(p);
    }

    @Transactional
    public void enterRefundPending(UUID paymentId, String actorType) {
        PaymentEntity p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
        if (p.getStatus() != PaymentStatus.REFUND_PENDING) {
            p.setStatusBeforeRefund(p.getStatus().name());
            transition(p, PaymentStatus.REFUND_PENDING, "Refund initiated", actorType);
            paymentRepository.save(p);
        }
    }

    @Transactional
    public void updateStatusAfterRefundResolution(UUID paymentId, long totalCompletedMinor,
                                                  long pendingCount, String actorType) {
        PaymentEntity p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
        if (pendingCount > 0) {
            return; // Remain REFUND_PENDING while other refunds are pending
        }
        long captured = p.getCapturedAmountMinor() != null ? p.getCapturedAmountMinor() : 0L;
        if (totalCompletedMinor == 0L) {
            PaymentStatus restore = p.getStatusBeforeRefund() != null
                    ? PaymentStatus.valueOf(p.getStatusBeforeRefund())
                    : (p.getSettledAt() != null ? PaymentStatus.SETTLED : PaymentStatus.CAPTURED);
            transition(p, restore, "All pending refunds failed; restored prior state", actorType);
        } else if (totalCompletedMinor >= captured) {
            transition(p, PaymentStatus.REFUNDED, "Full amount refunded", actorType);
        } else {
            transition(p, PaymentStatus.PARTIALLY_REFUNDED, "Partial refund completed", actorType);
        }
        paymentRepository.save(p);
    }

    @Transactional(readOnly = true)
    public List<PaymentSnapshot> findUnsettledCapturedPayments() {
        return paymentRepository.findUnsettledCaptured().stream().map(this::toSnapshot).toList();
    }

    @Transactional
    public void markPaymentSettled(UUID paymentId, UUID settlementId, Instant settledAt) {
        PaymentEntity p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
        p.setSettledAt(settledAt);
        p.setSettlementId(settlementId);
        // Resolution A4: only transition status to SETTLED if currently CAPTURED
        if (p.getStatus() == PaymentStatus.CAPTURED) {
            transition(p, PaymentStatus.SETTLED, "Batch settlement completed", "WORKER");
        }
        outboxService.enqueue(p.getId(), EventTypes.PAYMENT_SETTLED, p.getCorrelationId(),
                Map.of("payment_id", p.getId(), "settlement_id", settlementId));
        paymentRepository.save(p);
    }

    @Transactional(readOnly = true)
    public long countUnknownAttempts() {
        return attemptRepository.countByStatus("UNKNOWN");
    }

    private void applyCaptureSuccess(PaymentEntity p, String actorType, UUID correlationId) {
        p.setCapturedAmountMinor(p.getAmountMinor());
        transition(p, PaymentStatus.CAPTURED, "Captured by provider", actorType);
        orderService.markPaid(p.getOrderId());

        CurrencyCode currency = CurrencyCode.INR;
        UUID customerClearing = ledgerPostingService.ensureCustomerClearingAccount(p.getCustomerId(), currency);
        UUID merchantPayable = ledgerPostingService.ensureMerchantPayableAccount(p.getMerchantId(), currency);
        UUID paymentClearing = ledgerPostingService.getPlatformAccountId(AccountCode.PAYMENT_CLEARING, currency);
        UUID feeRevenue = ledgerPostingService.getPlatformAccountId(AccountCode.FEE_REVENUE, currency);

        // Journal 1: CAPTURE (Dr CUSTOMER_CLEARING, Cr MERCHANT_PAYABLE)
        ledgerPostingService.postJournal(JournalType.CAPTURE, SourceType.PAYMENT, p.getId(), currency, List.of(
                EntryLine.debit(customerClearing, p.getAmountMinor()),
                EntryLine.credit(merchantPayable, p.getAmountMinor())
        ));

        // Journal 2: CAPTURE_PROVIDER (Dr PAYMENT_CLEARING, Cr CUSTOMER_CLEARING)
        ledgerPostingService.postJournal(JournalType.CAPTURE_PROVIDER, SourceType.PAYMENT, p.getId(), currency, List.of(
                EntryLine.debit(paymentClearing, p.getAmountMinor()),
                EntryLine.credit(customerClearing, p.getAmountMinor())
        ));

        // Journal 3: FEE (Dr MERCHANT_PAYABLE, Cr FEE_REVENUE)
        MerchantDto merchant = merchantService.getById(p.getMerchantId());
        long feeMinor = Money.inr(p.getAmountMinor()).feeBps(merchant.feeBps()).amountMinor();
        if (feeMinor > 0) {
            ledgerPostingService.postJournal(JournalType.FEE, SourceType.PAYMENT, p.getId(), currency, List.of(
                    EntryLine.debit(merchantPayable, feeMinor),
                    EntryLine.credit(feeRevenue, feeMinor)
            ));
        }

        outboxService.enqueue(p.getId(), EventTypes.PAYMENT_CAPTURED, correlationId,
                Map.of("payment_id", p.getId(), "merchant_id", p.getMerchantId(),
                        "amount_minor", p.getAmountMinor(), "fee_minor", feeMinor));
    }

    private void ensureNoUnknownAttempt(UUID paymentId) {
        if (attemptRepository.existsByPaymentIdAndStatus(paymentId, "UNKNOWN")) {
            throw new LedgerflowException(ErrorCode.PAYMENT_ATTEMPT_UNKNOWN,
                    "Payment has an unresolved UNKNOWN provider attempt", false);
        }
    }

    private void transition(PaymentEntity p, PaymentStatus next, String reason, String actorType) {
        PaymentStatus current = p.getStatus();
        if (!current.canTransitionTo(next)) {
            throw new LedgerflowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Illegal transition from " + current + " to " + next, false);
        }
        p.setStatus(next);
        historyRepository.save(new PaymentStateHistoryEntity(
                UuidGenerator.nextV7(), p.getId(), current.name(), next.name(),
                reason, actorType, Instant.now()
        ));
    }

    private void validateCreateCommand(UUID merchantId, CreatePaymentCommand cmd) {
        if (cmd.orderId() == null || cmd.customerId() == null || cmd.amountMinor() <= 0) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "order_id, customer_id, and positive amount_minor are required", false);
        }
        CurrencyCode.fromString(cmd.currency());
        if (!"automatic".equals(cmd.captureMethod()) && !"manual".equals(cmd.captureMethod())) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "capture_method must be automatic or manual", false);
        }
        customerService.getForMerchant(cmd.customerId(), merchantId);
        OrderDto order = orderService.getForMerchant(cmd.orderId(), merchantId);
        if (order.amountMinor() != cmd.amountMinor()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Payment amount_minor must match order amount_minor", false);
        }
    }

    private PaymentSnapshot toSnapshot(PaymentEntity p) {
        return new PaymentSnapshot(p.getId(), p.getMerchantId(), p.getCustomerId(),
                p.getAmountMinor(), p.getCapturedAmountMinor(), p.getCurrency(),
                p.getStatus(), p.getSettledAt(), p.getCorrelationId());
    }

    private PaymentDto toDto(PaymentEntity p) {
        List<AttemptDto> attempts = attemptRepository.findByPaymentIdOrderByCreatedAtAsc(p.getId()).stream()
                .map(a -> new AttemptDto(a.getId(), a.getKind(), a.getStatus(),
                        a.getProviderReference(), a.getErrorCode(), a.getCreatedAt()))
                .toList();
        List<StateHistoryDto> history = historyRepository.findByPaymentIdOrderByCreatedAtAsc(p.getId()).stream()
                .map(h -> new StateHistoryDto(h.getId(), h.getFromStatus(), h.getToStatus(),
                        h.getReason(), h.getActorType(), h.getCreatedAt()))
                .toList();
        return new PaymentDto(
                p.getId(), p.getMerchantId(), p.getCustomerId(), p.getOrderId(),
                p.getAmountMinor(), p.getAuthorizedAmountMinor(), p.getCapturedAmountMinor(),
                p.getCurrency(), p.getStatus(), p.getCaptureMethod(), p.getSettledAt(),
                p.getAuthorizationExpiresAt(), p.getCancelledReason(), p.getCreatedAt(),
                attempts, history
        );
    }
}
