package com.ledgerflow.order.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false)
    private String status;

    @Column(name = "merchant_order_ref", nullable = false)
    private String merchantOrderRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrderEntity() {
    }

    public OrderEntity(UUID id, UUID merchantId, UUID customerId, long amountMinor,
                       String currency, String status, String merchantOrderRef, Instant createdAt) {
        this.id = id;
        this.merchantId = merchantId;
        this.customerId = customerId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.merchantOrderRef = merchantOrderRef;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getCustomerId() { return customerId; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMerchantOrderRef() { return merchantOrderRef; }
    public Instant getCreatedAt() { return createdAt; }
}
