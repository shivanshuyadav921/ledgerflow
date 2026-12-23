package com.ledgerflow.ledger.internal;

import com.ledgerflow.ledger.JournalType;
import com.ledgerflow.ledger.SourceType;
import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "ledger_journals")
public class LedgerJournalEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "journal_type", nullable = false)
    private JournalType journalType;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false)
    private SourceType sourceType;

    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerJournalEntity() {
    }

    public LedgerJournalEntity(UUID id, JournalType journalType, SourceType sourceType,
                               UUID sourceId, String currency, Instant postedAt, Instant createdAt) {
        this.id = id;
        this.journalType = journalType;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.currency = currency;
        this.postedAt = postedAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public JournalType getJournalType() { return journalType; }
    public SourceType getSourceType() { return sourceType; }
    public UUID getSourceId() { return sourceId; }
    public String getCurrency() { return currency; }
    public Instant getPostedAt() { return postedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
