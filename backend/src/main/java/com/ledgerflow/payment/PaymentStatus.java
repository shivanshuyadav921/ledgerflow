package com.ledgerflow.payment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum PaymentStatus {
    CREATED,
    PENDING,
    AUTHORIZED,
    DECLINED,
    FAILED,
    CANCELLED,
    CAPTURED,
    SETTLED,
    REFUND_PENDING,
    PARTIALLY_REFUNDED,
    REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = Map.ofEntries(
            Map.entry(CREATED, EnumSet.of(PENDING, CANCELLED)),
            Map.entry(PENDING, EnumSet.of(AUTHORIZED, DECLINED, FAILED)),
            Map.entry(AUTHORIZED, EnumSet.of(CAPTURED, CANCELLED)),
            Map.entry(CAPTURED, EnumSet.of(SETTLED, REFUND_PENDING)),
            Map.entry(SETTLED, EnumSet.of(REFUND_PENDING)),
            Map.entry(REFUND_PENDING, EnumSet.of(PARTIALLY_REFUNDED, REFUNDED, CAPTURED, SETTLED)),
            Map.entry(PARTIALLY_REFUNDED, EnumSet.of(REFUND_PENDING)),
            Map.entry(DECLINED, EnumSet.noneOf(PaymentStatus.class)),
            Map.entry(FAILED, EnumSet.noneOf(PaymentStatus.class)),
            Map.entry(CANCELLED, EnumSet.noneOf(PaymentStatus.class)),
            Map.entry(REFUNDED, EnumSet.noneOf(PaymentStatus.class))
    );

    public boolean canTransitionTo(PaymentStatus next) {
        return ALLOWED.getOrDefault(this, Set.of()).contains(next);
    }
}
