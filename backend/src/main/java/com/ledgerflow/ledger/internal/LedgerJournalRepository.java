package com.ledgerflow.ledger.internal;

import com.ledgerflow.ledger.JournalType;
import com.ledgerflow.ledger.SourceType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LedgerJournalRepository extends JpaRepository<LedgerJournalEntity, UUID> {
    Optional<LedgerJournalEntity> findBySourceTypeAndSourceIdAndJournalType(
            SourceType sourceType, UUID sourceId, JournalType journalType);

    Page<LedgerJournalEntity> findBySourceTypeAndSourceId(
            SourceType sourceType, UUID sourceId, Pageable pageable);

    @org.springframework.data.jpa.repository.Query("""
            SELECT DISTINCT j FROM LedgerJournalEntity j
            JOIN LedgerEntryEntity e ON e.journalId = j.id
            JOIN LedgerAccountEntity a ON a.id = e.accountId
            WHERE a.merchantId = :merchantId
            """)
    Page<LedgerJournalEntity> findByMerchantAccountEntries(
            @org.springframework.data.repository.query.Param("merchantId") UUID merchantId,
            Pageable pageable);

    @org.springframework.data.jpa.repository.Query("""
            SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END
            FROM LedgerEntryEntity e
            JOIN LedgerAccountEntity a ON a.id = e.accountId
            WHERE e.journalId = :journalId AND a.merchantId = :merchantId
            """)
    boolean isJournalVisibleToMerchant(
            @org.springframework.data.repository.query.Param("journalId") UUID journalId,
            @org.springframework.data.repository.query.Param("merchantId") UUID merchantId);
}
