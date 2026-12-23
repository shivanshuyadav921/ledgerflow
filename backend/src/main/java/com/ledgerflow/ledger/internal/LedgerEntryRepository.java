package com.ledgerflow.ledger.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntryEntity, UUID> {
    List<LedgerEntryEntity> findByJournalIdOrderByCreatedAtAsc(UUID journalId);

    @Query("SELECT COALESCE(SUM(e.debitMinor), 0) FROM LedgerEntryEntity e WHERE e.accountId = :accountId")
    long sumDebitsByAccount(@Param("accountId") UUID accountId);

    @Query("SELECT COALESCE(SUM(e.creditMinor), 0) FROM LedgerEntryEntity e WHERE e.accountId = :accountId")
    long sumCreditsByAccount(@Param("accountId") UUID accountId);
}
