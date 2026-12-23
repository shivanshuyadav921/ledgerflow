package com.ledgerflow.ledger;

public enum AccountCode {
    CUSTOMER_CLEARING(NormalSide.DEBIT),
    MERCHANT_PAYABLE(NormalSide.CREDIT),
    PAYMENT_CLEARING(NormalSide.DEBIT),
    PLATFORM_CASH(NormalSide.DEBIT),
    REFUND_PAYABLE(NormalSide.CREDIT),
    FEE_REVENUE(NormalSide.CREDIT);

    private final NormalSide normalSide;

    AccountCode(NormalSide normalSide) {
        this.normalSide = normalSide;
    }

    public NormalSide normalSide() {
        return normalSide;
    }

    public enum NormalSide {
        DEBIT, CREDIT
    }
}
