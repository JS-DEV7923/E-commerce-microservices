package com.ecommerce.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        Long orderId,
        BigDecimal amount,
        String currency,
        String status,
        String providerReference,
        String failureReason,
        Instant createdAt,
        Instant updatedAt
) {
}
