package com.ecommerce.payment.service;

import com.ecommerce.payment.dto.CreatePaymentRequest;
import com.ecommerce.payment.model.PaymentOperationType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

public final class RequestHashUtil {

    private RequestHashUtil() {
    }

    public static String generateHash(CreatePaymentRequest request) {
        String payload = request.orderId()
                + ":" + request.amount().toPlainString()
                + ":" + request.currency();

        return hash(payload);
    }

    public static String generateHash(
            UUID paymentId,
            PaymentOperationType operationType
    ) {
        return hash(paymentId + ":" + operationType.name());
    }

    private static String hash(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(
                    "SHA-256 algorithm is unavailable", ex);
        }
    }
}
