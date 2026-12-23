package com.ledgerflow.ledger.internal;

import com.ledgerflow.ledger.AccountCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccountEntity, UUID> {

    Optional<LedgerAccountEntity> findByCodeAndCurrencyAndMerchantIdIsNullAndCustomerIdIsNull(
            AccountCode code, String currency);

    Optional<LedgerAccountEntity> findByCodeAndMerchantIdAndCurrency(
            AccountCode code, UUID merchantId, String currency);

    Optional<LedgerAccountEntity> findByCodeAndCustomerIdAndCurrency(
            AccountCode code, UUID customerId, String currency);

    List<LedgerAccountEntity> findByMerchantId(UUID merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM LedgerAccountEntity a WHERE a.id IN :ids ORDER BY a.id ASC")
    List<LedgerAccountEntity> findAllByIdOrderByIdForUpdate(@Param("ids") List<UUID> ids);
}
