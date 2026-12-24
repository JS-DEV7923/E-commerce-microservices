package com.ecommerce.payment.service;

public record PaymentAuthorizationResult(
        boolean approved,
        String providerReference,
        String failureReason
) {

    public static PaymentAuthorizationResult approved(String providerReference) {
        return new PaymentAuthorizationResult(true, providerReference, null);
    }

    public static PaymentAuthorizationResult declined(String failureReason) {
        return new PaymentAuthorizationResult(false, null, failureReason);
    }
}
