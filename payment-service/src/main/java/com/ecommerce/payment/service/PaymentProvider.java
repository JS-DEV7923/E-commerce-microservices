package com.ecommerce.payment.service;

import com.ecommerce.payment.model.Payment;

public interface PaymentProvider {

    PaymentAuthorizationResult authorize(Payment payment);
}
