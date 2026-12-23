package com.ledgerflow.ledger;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record LedgerAccountDto(
        UUID id,
        AccountCode code,
        AccountCode.NormalSide normalSide,
        UUID merchantId,
        UUID customerId,
        String currency,
        long balanceMinor,
        Instant createdAt
) {
    public record EntryLine(UUID accountId, long debitMinor, long creditMinor) {
        public static EntryLine debit(UUID accountId, long amountMinor) {
            return new EntryLine(accountId, amountMinor, 0L);
        }

        public static EntryLine credit(UUID accountId, long amountMinor) {
            return new EntryLine(accountId, 0L, amountMinor);
        }
    }

    public record JournalEntryDto(
            UUID id,
            UUID accountId,
            long debitMinor,
            long creditMinor,
            String currency,
            Instant postedAt
    ) {}

    public record JournalDto(
            UUID id,
            JournalType journalType,
            SourceType sourceType,
            UUID sourceId,
            String currency,
            Instant postedAt,
            List<JournalEntryDto> entries
    ) {}

    public record MismatchDto(
            UUID accountId,
            AccountCode code,
            long cachedBalanceMinor,
            long sumMinor
    ) {}

    public record ReconciliationReportDto(
            List<MismatchDto> mismatches,
            Instant checkedAt
    ) {}
}
