package com.ledgerflow.events;

public final class EventTypes {
    private EventTypes() {}

    public static final String PAYMENT_CREATED = "PaymentCreated";
    public static final String PAYMENT_AUTHORIZED = "PaymentAuthorized";
    public static final String PAYMENT_CAPTURED = "PaymentCaptured";
    public static final String PAYMENT_DECLINED = "PaymentDeclined";
    public static final String PAYMENT_SETTLED = "PaymentSettled";
    public static final String REFUND_CREATED = "RefundCreated";
    public static final String REFUND_COMPLETED = "RefundCompleted";
    public static final String WEBHOOK_DELIVERY_REQUESTED = "WebhookDeliveryRequested";
}
