package com.ecommerce.payment.exception;

import com.ecommerce.payment.model.PaymentStatus;

import java.util.UUID;

public class InvalidPaymentStateException extends RuntimeException {

    public InvalidPaymentStateException(
            UUID paymentId,
            PaymentStatus currentStatus,
            PaymentStatus expectedStatus,
            PaymentStatus nextStatus
    ) {
        super("Payment " + paymentId
                + " is " + currentStatus
                + "; expected " + expectedStatus
                + " before it can become " + nextStatus);
    }
}
