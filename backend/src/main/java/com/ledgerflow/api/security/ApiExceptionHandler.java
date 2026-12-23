package com.ledgerflow.api.security;

import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    public record ErrorBody(
            String code,
            String message,
            boolean retryable,
            Map<String, Object> details
    ) {}

    @ExceptionHandler(LedgerflowException.class)
    public ResponseEntity<ErrorBody> handleLedgerflow(LedgerflowException ex) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.code().httpStatus());
        if (ex.retryAfterSeconds() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()));
        }
        return builder.body(new ErrorBody(ex.code().name(), ex.getMessage(), ex.retryable(), ex.details()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .findFirst()
                .orElse("Validation failed");
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.httpStatus())
                .body(new ErrorBody(ErrorCode.VALIDATION_ERROR.name(), msg, false, Map.of()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorBody> handleGeneric(Exception ex) {
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.httpStatus())
                .body(new ErrorBody(ErrorCode.INTERNAL_ERROR.name(), "Internal server error", false, Map.of()));
    }
}
