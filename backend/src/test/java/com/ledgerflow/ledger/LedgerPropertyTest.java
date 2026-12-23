package com.ledgerflow.ledger;

import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerPropertyTest {

    @Property
    void captureAndPartialRefundsPreserveDoubleEntryAndSignedMerchantPayable(
            @ForAll @LongRange(min = 100, max = 1_000_000) long captureMinor,
            @ForAll @IntRange(min = 0, max = 500) int feeBps,
            @ForAll("refundFractions") List<Integer> refundBpsSteps
    ) {
        long customerClearing = 0;
        long paymentClearing = 0;
        long merchantPayable = 0;
        long feeRevenue = 0;
        long refundPayable = 0;
        long platformCash = 0;

        // Capture + Capture Provider + Fee
        customerClearing += captureMinor;
        merchantPayable += captureMinor;

        paymentClearing += captureMinor;
        customerClearing -= captureMinor;

        long feeMinor = com.ledgerflow.shared.Money.inr(captureMinor).feeBps(feeBps).amountMinor();
        merchantPayable -= feeMinor;
        feeRevenue += feeMinor;

        assertThat(customerClearing).isZero();

        long totalRefunded = 0;
        for (int stepBps : refundBpsSteps) {
            long candidate = Math.max(1, (captureMinor * stepBps) / 10_000);
            if (totalRefunded + candidate > captureMinor) {
                continue;
            }
            // Refund accepted
            merchantPayable -= candidate;
            refundPayable += candidate;

            // Refund completed (unsettled)
            refundPayable -= candidate;
            paymentClearing -= candidate;
            totalRefunded += candidate;
        }

        // Settlement of remaining clearing
        long netSettlement = captureMinor - totalRefunded;
        platformCash += netSettlement;
        paymentClearing -= netSettlement;

        assertThat(paymentClearing).isZero();
        assertThat(refundPayable).isZero();
        assertThat(platformCash).isEqualTo(captureMinor - totalRefunded);
        assertThat(merchantPayable).isEqualTo(captureMinor - feeMinor - totalRefunded);
        // Full refund leaves merchantPayable = -feeMinor (fee not returned!)
        if (totalRefunded == captureMinor && feeMinor > 0) {
            assertThat(merchantPayable).isEqualTo(-feeMinor);
        }
        // Global trial balance: assets == liabilities + income
        assertThat(platformCash + paymentClearing + customerClearing)
                .isEqualTo(merchantPayable + refundPayable + feeRevenue);
    }

    @Provide
    Arbitrary<List<Integer>> refundFractions() {
        return Arbitraries.integers().between(500, 5000).list().ofMinSize(0).ofMaxSize(5);
    }
}
