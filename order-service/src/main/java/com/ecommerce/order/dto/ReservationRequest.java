package com.ecommerce.order.dto;

import java.util.UUID;

public record ReservationRequest(
                UUID reservationId,
                Integer quantity) {
}