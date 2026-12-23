package com.ledgerflow.ledger;

import com.ledgerflow.ledger.LedgerAccountDto.EntryLine;
import com.ledgerflow.ledger.LedgerAccountDto.JournalDto;
import com.ledgerflow.ledger.LedgerAccountDto.JournalEntryDto;
import com.ledgerflow.ledger.internal.*;
import com.ledgerflow.shared.CurrencyCode;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class LedgerPostingService {

    private final LedgerAccountRepository accountRepository;
    private final LedgerJournalRepository journalRepository;
    private final LedgerEntryRepository entryRepository;

    public LedgerPostingService(LedgerAccountRepository accountRepository,
                                LedgerJournalRepository journalRepository,
                                LedgerEntryRepository entryRepository) {
        this.accountRepository = accountRepository;
        this.journalRepository = journalRepository;
        this.entryRepository = entryRepository;
    }

    @Transactional(readOnly = true)
    public UUID getPlatformAccountId(AccountCode code, CurrencyCode currency) {
        if (code == AccountCode.MERCHANT_PAYABLE || code == AccountCode.CUSTOMER_CLEARING) {
            throw new IllegalArgumentException(code + " is not a platform account");
        }
        return accountRepository
                .findByCodeAndCurrencyAndMerchantIdIsNullAndCustomerIdIsNull(code, currency.name())
                .orElseThrow(() -> new IllegalStateException("Missing platform account " + code))
                .getId();
    }

    @Transactional
    public UUID ensureMerchantPayableAccount(UUID merchantId, CurrencyCode currency) {
        return accountRepository.findByCodeAndMerchantIdAndCurrency(AccountCode.MERCHANT_PAYABLE, merchantId, currency.name())
                .map(LedgerAccountEntity::getId)
                .orElseGet(() -> {
                    try {
                        LedgerAccountEntity saved = accountRepository.saveAndFlush(new LedgerAccountEntity(
                                UuidGenerator.nextV7(),
                                AccountCode.MERCHANT_PAYABLE,
                                AccountCode.MERCHANT_PAYABLE.normalSide(),
                                merchantId,
                                null,
                                currency.name(),
                                0L,
                                Instant.now()
                        ));
                        return saved.getId();
                    } catch (DataIntegrityViolationException e) {
                        return accountRepository
                                .findByCodeAndMerchantIdAndCurrency(AccountCode.MERCHANT_PAYABLE, merchantId, currency.name())
                                .orElseThrow(() -> e)
                                .getId();
                    }
                });
    }

    @Transactional
    public UUID ensureCustomerClearingAccount(UUID customerId, CurrencyCode currency) {
        return accountRepository.findByCodeAndCustomerIdAndCurrency(AccountCode.CUSTOMER_CLEARING, customerId, currency.name())
                .map(LedgerAccountEntity::getId)
                .orElseGet(() -> {
                    try {
                        LedgerAccountEntity saved = accountRepository.saveAndFlush(new LedgerAccountEntity(
                                UuidGenerator.nextV7(),
                                AccountCode.CUSTOMER_CLEARING,
                                AccountCode.CUSTOMER_CLEARING.normalSide(),
                                null,
                                customerId,
                                currency.name(),
                                0L,
                                Instant.now()
                        ));
                        return saved.getId();
                    } catch (DataIntegrityViolationException e) {
                        return accountRepository
                                .findByCodeAndCustomerIdAndCurrency(AccountCode.CUSTOMER_CLEARING, customerId, currency.name())
                                .orElseThrow(() -> e)
                                .getId();
                    }
                });
    }

    /**
     * Posts an immutable balanced journal, locking all involved accounts in ascending UUID order.
     */
    @Transactional
    public JournalDto postJournal(JournalType journalType, SourceType sourceType, UUID sourceId,
                                  CurrencyCode currency, List<EntryLine> lines) {
        if (lines == null || lines.size() < 2) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Journal must have at least 2 entries", false);
        }
        long sumDebits = 0L;
        long sumCredits = 0L;
        Set<UUID> accountIds = new TreeSet<>();
        for (EntryLine line : lines) {
            if (line.debitMinor() < 0 || line.creditMinor() < 0
                    || (line.debitMinor() == 0) == (line.creditMinor() == 0)) {
                throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                        "Each entry must have exactly one positive side", false);
            }
            sumDebits = Math.addExact(sumDebits, line.debitMinor());
            sumCredits = Math.addExact(sumCredits, line.creditMinor());
            accountIds.add(line.accountId());
        }
        if (sumDebits != sumCredits || sumDebits <= 0) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Journal is unbalanced: debits=" + sumDebits + ", credits=" + sumCredits, false);
        }

        // Lock accounts in deterministic ascending UUID order to prevent deadlocks
        List<UUID> sortedIds = new ArrayList<>(accountIds);
        List<LedgerAccountEntity> lockedAccounts = accountRepository.findAllByIdOrderByIdForUpdate(sortedIds);
        if (lockedAccounts.size() != sortedIds.size()) {
            throw new LedgerflowException(ErrorCode.NOT_FOUND, "One or more ledger accounts not found", false);
        }
        Map<UUID, LedgerAccountEntity> accountMap = new HashMap<>();
        for (LedgerAccountEntity acc : lockedAccounts) {
            if (!currency.name().equals(acc.getCurrency())) {
                throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Account currency mismatch", false);
            }
            accountMap.put(acc.getId(), acc);
        }

        Instant now = Instant.now();
        UUID journalId = UuidGenerator.nextV7();
        LedgerJournalEntity journal = journalRepository.save(new LedgerJournalEntity(
                journalId, journalType, sourceType, sourceId, currency.name(), now, now
        ));

        List<LedgerEntryEntity> savedEntries = new ArrayList<>(lines.size());
        for (EntryLine line : lines) {
            LedgerEntryEntity entry = entryRepository.save(new LedgerEntryEntity(
                    UuidGenerator.nextV7(),
                    journal.getId(),
                    line.accountId(),
                    line.debitMinor(),
                    line.creditMinor(),
                    currency.name(),
                    now,
                    now
            ));
            savedEntries.add(entry);

            LedgerAccountEntity acc = accountMap.get(line.accountId());
            long delta = computeBalanceDelta(acc.getNormalSide(), line.debitMinor(), line.creditMinor());
            acc.setBalanceMinor(Math.addExact(acc.getBalanceMinor(), delta));
        }
        accountRepository.saveAll(lockedAccounts);

        return toJournalDto(journal, savedEntries);
    }

    public static long computeBalanceDelta(AccountCode.NormalSide normalSide, long debitMinor, long creditMinor) {
        return normalSide == AccountCode.NormalSide.DEBIT
                ? Math.subtractExact(debitMinor, creditMinor)
                : Math.subtractExact(creditMinor, debitMinor);
    }

    @Transactional(readOnly = true)
    public List<LedgerAccountDto> listAccountsForMerchant(UUID merchantId) {
        return accountRepository.findByMerchantId(merchantId).stream().map(this::toAccountDto).toList();
    }

    @Transactional(readOnly = true)
    public List<LedgerAccountDto> listAllAccounts() {
        return accountRepository.findAll().stream().map(this::toAccountDto).toList();
    }

    @Transactional(readOnly = true)
    public LedgerAccountDto getAccount(UUID id) {
        return accountRepository.findById(id)
                .map(this::toAccountDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Ledger account not found", false));
    }

    @Transactional(readOnly = true)
    public Page<JournalDto> listJournals(SourceType sourceType, UUID sourceId, Pageable pageable) {
        Page<LedgerJournalEntity> page = (sourceType != null && sourceId != null)
                ? journalRepository.findBySourceTypeAndSourceId(sourceType, sourceId, pageable)
                : journalRepository.findAll(pageable);
        return page.map(j -> toJournalDto(j, entryRepository.findByJournalIdOrderByCreatedAtAsc(j.getId())));
    }

    @Transactional(readOnly = true)
    public Page<JournalDto> listJournalsForMerchant(UUID merchantId, Pageable pageable) {
        return journalRepository.findByMerchantAccountEntries(merchantId, pageable)
                .map(j -> toJournalDto(j, entryRepository.findByJournalIdOrderByCreatedAtAsc(j.getId())));
    }

    @Transactional(readOnly = true)
    public JournalDto getJournalForMerchant(UUID journalId, UUID merchantId) {
        if (!journalRepository.isJournalVisibleToMerchant(journalId, merchantId)) {
            throw new LedgerflowException(ErrorCode.NOT_FOUND, "Ledger journal not found", false);
        }
        return getJournal(journalId);
    }

    @Transactional(readOnly = true)
    public JournalDto getJournal(UUID journalId) {
        LedgerJournalEntity journal = journalRepository.findById(journalId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Ledger journal not found", false));
        return toJournalDto(journal, entryRepository.findByJournalIdOrderByCreatedAtAsc(journalId));
    }

    private LedgerAccountDto toAccountDto(LedgerAccountEntity e) {
        return new LedgerAccountDto(e.getId(), e.getCode(), e.getNormalSide(),
                e.getMerchantId(), e.getCustomerId(), e.getCurrency(), e.getBalanceMinor(), e.getCreatedAt());
    }

    private JournalDto toJournalDto(LedgerJournalEntity j, List<LedgerEntryEntity> entries) {
        return new JournalDto(
                j.getId(), j.getJournalType(), j.getSourceType(), j.getSourceId(),
                j.getCurrency(), j.getPostedAt(),
                entries.stream().map(e -> new JournalEntryDto(
                        e.getId(), e.getAccountId(), e.getDebitMinor(), e.getCreditMinor(),
                        e.getCurrency(), e.getPostedAt())).toList()
        );
    }
}
