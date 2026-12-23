package com.ledgerflow.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable monetary value in integer minor units (paise for INR).
 */
public record Money(long amountMinor, CurrencyCode currency) {

    public Money {
        Objects.requireNonNull(currency, "currency must not be null");
    }

    public static Money of(long amountMinor, CurrencyCode currency) {
        return new Money(amountMinor, currency);
    }

    public static Money inr(long paise) {
        return new Money(paise, CurrencyCode.INR);
    }

    public Money requirePositive() {
        if (amountMinor <= 0) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Amount must be positive", false);
        }
        return this;
    }

    public Money add(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(this.amountMinor, other.amountMinor), currency);
    }

    public Money subtract(Money other) {
        requireSameCurrency(other);
        return new Money(Math.subtractExact(this.amountMinor, other.amountMinor), currency);
    }

    /**
     * Computes basis-points fee using integer HALF_UP rounding.
     */
    public Money feeBps(int bps) {
        if (bps < 0 || bps > 10_000) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "fee_bps must be between 0 and 10000", false);
        }
        BigDecimal fee = BigDecimal.valueOf(amountMinor)
                .multiply(BigDecimal.valueOf(bps))
                .divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP);
        return new Money(fee.longValueExact(), currency);
    }

    private void requireSameCurrency(Money other) {
        if (this.currency != other.currency) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Currency mismatch: " + this.currency + " vs " + other.currency, false);
        }
    }
}
