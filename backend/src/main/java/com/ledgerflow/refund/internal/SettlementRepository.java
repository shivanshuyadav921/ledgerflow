package com.ledgerflow.refund.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface SettlementRepository extends JpaRepository<SettlementEntity, UUID> {
}
