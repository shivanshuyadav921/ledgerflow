package com.ledgerflow.refund.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "settlements")
public class SettlementEntity {

    @Id
    private UUID id;

    @Column(name = "run_at", nullable = false)
    private Instant runAt;

    @Column(name = "payment_count", nullable = false)
    private int paymentCount;

    @Column(name = "total_minor", nullable = false)
    private long totalMinor;

    @Column(nullable = false)
    private String status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SettlementEntity() {
    }

    public SettlementEntity(UUID id, Instant runAt, int paymentCount, long totalMinor, String status, Instant createdAt) {
        this.id = id;
        this.runAt = runAt;
        this.paymentCount = paymentCount;
        this.totalMinor = totalMinor;
        this.status = status;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public Instant getRunAt() { return runAt; }
    public int getPaymentCount() { return paymentCount; }
    public long getTotalMinor() { return totalMinor; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
