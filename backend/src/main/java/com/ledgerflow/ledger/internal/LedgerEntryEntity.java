package com.ledgerflow.ledger.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntryEntity {

    @Id
    private UUID id;

    @Column(name = "journal_id", nullable = false)
    private UUID journalId;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "debit_minor", nullable = false)
    private long debitMinor;

    @Column(name = "credit_minor", nullable = false)
    private long creditMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntryEntity() {
    }

    public LedgerEntryEntity(UUID id, UUID journalId, UUID accountId,
                             long debitMinor, long creditMinor, String currency,
                             Instant postedAt, Instant createdAt) {
        this.id = id;
        this.journalId = journalId;
        this.accountId = accountId;
        this.debitMinor = debitMinor;
        this.creditMinor = creditMinor;
        this.currency = currency;
        this.postedAt = postedAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getJournalId() { return journalId; }
    public UUID getAccountId() { return accountId; }
    public long getDebitMinor() { return debitMinor; }
    public long getCreditMinor() { return creditMinor; }
    public String getCurrency() { return currency; }
    public Instant getPostedAt() { return postedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
