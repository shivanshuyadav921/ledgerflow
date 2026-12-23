package com.ledgerflow.payment.internal;

import com.ledgerflow.payment.PaymentStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class PaymentEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(name = "authorized_amount_minor")
    private Long authorizedAmountMinor;

    @Column(name = "captured_amount_minor")
    private Long capturedAmountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "status_before_refund")
    private String statusBeforeRefund;

    @Version
    @Column(nullable = false)
    private int version;

    @Column(name = "capture_method", nullable = false)
    private String captureMethod;

    @Column(name = "authorization_expires_at")
    private Instant authorizationExpiresAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "settlement_id")
    private UUID settlementId;

    @Column(name = "correlation_id", nullable = false)
    private UUID correlationId;

    @Column(name = "cancelled_reason")
    private String cancelledReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PaymentEntity() {
    }

    public PaymentEntity(UUID id, UUID merchantId, UUID customerId, UUID orderId,
                         long amountMinor, String currency, PaymentStatus status,
                         String captureMethod, UUID correlationId, Instant createdAt) {
        this.id = id;
        this.merchantId = merchantId;
        this.customerId = customerId;
        this.orderId = orderId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.captureMethod = captureMethod;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getOrderId() { return orderId; }
    public long getAmountMinor() { return amountMinor; }
    public Long getAuthorizedAmountMinor() { return authorizedAmountMinor; }
    public void setAuthorizedAmountMinor(Long authorizedAmountMinor) { this.authorizedAmountMinor = authorizedAmountMinor; }
    public Long getCapturedAmountMinor() { return capturedAmountMinor; }
    public void setCapturedAmountMinor(Long capturedAmountMinor) { this.capturedAmountMinor = capturedAmountMinor; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public void setStatus(PaymentStatus status) { this.status = status; }
    public String getStatusBeforeRefund() { return statusBeforeRefund; }
    public void setStatusBeforeRefund(String statusBeforeRefund) { this.statusBeforeRefund = statusBeforeRefund; }
    public int getVersion() { return version; }
    public String getCaptureMethod() { return captureMethod; }
    public Instant getAuthorizationExpiresAt() { return authorizationExpiresAt; }
    public void setAuthorizationExpiresAt(Instant authorizationExpiresAt) { this.authorizationExpiresAt = authorizationExpiresAt; }
    public Instant getSettledAt() { return settledAt; }
    public void setSettledAt(Instant settledAt) { this.settledAt = settledAt; }
    public UUID getSettlementId() { return settlementId; }
    public void setSettlementId(UUID settlementId) { this.settlementId = settlementId; }
    public UUID getCorrelationId() { return correlationId; }
    public String getCancelledReason() { return cancelledReason; }
    public void setCancelledReason(String cancelledReason) { this.cancelledReason = cancelledReason; }
    public Instant getCreatedAt() { return createdAt; }
}
