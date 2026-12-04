package com.ecommerce.inventory.dto;

import java.util.UUID;

public record ReservationRequest(
                UUID reservationId,
                Integer quantity) {
}