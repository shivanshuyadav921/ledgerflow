package com.ledgerflow.payment;

import com.ledgerflow.ledger.AccountCode;
import com.ledgerflow.ledger.LedgerPostingService;
import com.ledgerflow.shared.Money;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentStateMachineTest {

    @Test
    void allowedTransitionsMatchSpec() {
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.PENDING)).isTrue();
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.CANCELLED)).isTrue();
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.CAPTURED)).isFalse();

        assertThat(PaymentStatus.PENDING.canTransitionTo(PaymentStatus.AUTHORIZED)).isTrue();
        assertThat(PaymentStatus.PENDING.canTransitionTo(PaymentStatus.DECLINED)).isTrue();
        assertThat(PaymentStatus.PENDING.canTransitionTo(PaymentStatus.FAILED)).isTrue();

        assertThat(PaymentStatus.AUTHORIZED.canTransitionTo(PaymentStatus.CAPTURED)).isTrue();
        assertThat(PaymentStatus.AUTHORIZED.canTransitionTo(PaymentStatus.CANCELLED)).isTrue();
        assertThat(PaymentStatus.AUTHORIZED.canTransitionTo(PaymentStatus.SETTLED)).isFalse();

        assertThat(PaymentStatus.CAPTURED.canTransitionTo(PaymentStatus.SETTLED)).isTrue();
        assertThat(PaymentStatus.CAPTURED.canTransitionTo(PaymentStatus.REFUND_PENDING)).isTrue();

        assertThat(PaymentStatus.SETTLED.canTransitionTo(PaymentStatus.REFUND_PENDING)).isTrue();
        assertThat(PaymentStatus.REFUND_PENDING.canTransitionTo(PaymentStatus.PARTIALLY_REFUNDED)).isTrue();
        assertThat(PaymentStatus.REFUND_PENDING.canTransitionTo(PaymentStatus.REFUNDED)).isTrue();
        assertThat(PaymentStatus.PARTIALLY_REFUNDED.canTransitionTo(PaymentStatus.REFUND_PENDING)).isTrue();
        assertThat(PaymentStatus.PARTIALLY_REFUNDED.canTransitionTo(PaymentStatus.REFUNDED)).isFalse();
    }

    @Test
    void feeRoundingIsHalfUp() {
        assertThat(Money.inr(10_000).feeBps(200).amountMinor()).isEqualTo(200L);
        assertThat(Money.inr(105).feeBps(250).amountMinor()).isEqualTo(3L); // 2.625 -> 3
        assertThat(Money.inr(100).feeBps(50).amountMinor()).isEqualTo(1L); // 0.5 -> 1 HALF_UP
    }

    @Test
    void signedAccountBalanceDeltaMatchesNormalSide() {
        assertThat(LedgerPostingService.computeBalanceDelta(AccountCode.NormalSide.DEBIT, 1000, 200)).isEqualTo(800L);
        assertThat(LedgerPostingService.computeBalanceDelta(AccountCode.NormalSide.CREDIT, 1000, 200)).isEqualTo(-800L);
    }
}
