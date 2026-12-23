package com.ledgerflow.ledger;

import com.ledgerflow.ledger.LedgerAccountDto.MismatchDto;
import com.ledgerflow.ledger.LedgerAccountDto.ReconciliationReportDto;
import com.ledgerflow.ledger.internal.LedgerAccountEntity;
import com.ledgerflow.ledger.internal.LedgerAccountRepository;
import com.ledgerflow.ledger.internal.LedgerEntryRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class LedgerReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(LedgerReconciliationService.class);

    private final LedgerAccountRepository accountRepository;
    private final LedgerEntryRepository entryRepository;
    private final AtomicInteger lastMismatchCount = new AtomicInteger(0);

    public LedgerReconciliationService(LedgerAccountRepository accountRepository,
                                       LedgerEntryRepository entryRepository,
                                       MeterRegistry meterRegistry) {
        this.accountRepository = accountRepository;
        this.entryRepository = entryRepository;
        meterRegistry.gauge("ledgerflow.ledger.reconciliation.mismatches", lastMismatchCount);
    }

    @Transactional(readOnly = true)
    public ReconciliationReportDto reconcile() {
        List<LedgerAccountEntity> accounts = accountRepository.findAll();
        List<MismatchDto> mismatches = new ArrayList<>();
        for (LedgerAccountEntity acc : accounts) {
            long sumDebits = entryRepository.sumDebitsByAccount(acc.getId());
            long sumCredits = entryRepository.sumCreditsByAccount(acc.getId());
            long expected = LedgerPostingService.computeBalanceDelta(acc.getNormalSide(), sumDebits, sumCredits);
            if (acc.getBalanceMinor() != expected) {
                mismatches.add(new MismatchDto(acc.getId(), acc.getCode(), acc.getBalanceMinor(), expected));
                log.error("Ledger balance mismatch on account {} ({}): cached={}, entriesSum={}",
                        acc.getId(), acc.getCode(), acc.getBalanceMinor(), expected);
            }
        }
        lastMismatchCount.set(mismatches.size());
        return new ReconciliationReportDto(mismatches, Instant.now());
    }
}
