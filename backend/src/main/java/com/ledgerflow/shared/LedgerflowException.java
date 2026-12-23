package com.ledgerflow.shared;

import java.util.Collections;
import java.util.Map;

public class LedgerflowException extends RuntimeException {

    private final ErrorCode code;
    private final boolean retryable;
    private final Map<String, Object> details;
    private final Integer retryAfterSeconds;

    public LedgerflowException(ErrorCode code, String message, boolean retryable) {
        this(code, message, retryable, Map.of(), null);
    }

    public LedgerflowException(ErrorCode code, String message, boolean retryable,
                               Map<String, Object> details, Integer retryAfterSeconds) {
        super(message);
        this.code = code;
        this.retryable = retryable;
        this.details = details == null ? Map.of() : Collections.unmodifiableMap(details);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public ErrorCode code() {
        return code;
    }

    public boolean retryable() {
        return retryable;
    }

    public Map<String, Object> details() {
        return details;
    }

    public Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
