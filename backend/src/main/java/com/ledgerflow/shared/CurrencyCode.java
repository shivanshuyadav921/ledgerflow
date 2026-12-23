package com.ledgerflow.shared;

public enum CurrencyCode {
    INR;

    public static CurrencyCode fromString(String code) {
        if (code == null || !"INR".equalsIgnoreCase(code.trim())) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Unsupported currency: only INR is supported in v1", false);
        }
        return INR;
    }
}
