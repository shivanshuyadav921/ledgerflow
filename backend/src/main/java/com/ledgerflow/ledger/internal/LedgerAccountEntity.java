package com.ledgerflow.ledger.internal;

import com.ledgerflow.ledger.AccountCode;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ledger_accounts")
public class LedgerAccountEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountCode code;

    @Enumerated(EnumType.STRING)
    @Column(name = "normal_side", nullable = false)
    private AccountCode.NormalSide normalSide;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "customer_id")
    private UUID customerId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerAccountEntity() {
    }

    public LedgerAccountEntity(UUID id, AccountCode code, AccountCode.NormalSide normalSide,
                               UUID merchantId, UUID customerId, String currency,
                               long balanceMinor, Instant createdAt) {
        this.id = id;
        this.code = code;
        this.normalSide = normalSide;
        this.merchantId = merchantId;
        this.customerId = customerId;
        this.currency = currency;
        this.balanceMinor = balanceMinor;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public AccountCode getCode() { return code; }
    public AccountCode.NormalSide getNormalSide() { return normalSide; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getCustomerId() { return customerId; }
    public String getCurrency() { return currency; }
    public long getBalanceMinor() { return balanceMinor; }
    public void setBalanceMinor(long balanceMinor) { this.balanceMinor = balanceMinor; }
    public Instant getCreatedAt() { return createdAt; }
}
