package com.ecommerce.payment.service;

import com.ecommerce.payment.model.Payment;
import com.ecommerce.payment.model.PaymentProviderOutcome;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.UUID;

@Service
public class SimulatedPaymentProvider implements PaymentProvider {

    private final PaymentProviderOutcome configuredOutcome;

    public SimulatedPaymentProvider(
            @Value("${payment.provider.simulation-outcome:SUCCESS}") String configuredOutcome
    ) {
        this.configuredOutcome = parseOutcome(configuredOutcome);
    }

    @Override
    public PaymentAuthorizationResult authorize(Payment payment) {
        if (configuredOutcome == PaymentProviderOutcome.DECLINE) {
            return PaymentAuthorizationResult.declined(
                    "SIMULATED_PROVIDER_DECLINE during authorization.");
        }

        return PaymentAuthorizationResult.approved(
                "simulated-" + UUID.randomUUID());
    }

    private PaymentProviderOutcome parseOutcome(String value) {
        try {
            return PaymentProviderOutcome.valueOf(
                    value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "payment.provider.simulation-outcome must be SUCCESS or DECLINE.",
                    ex);
        }
    }
}
