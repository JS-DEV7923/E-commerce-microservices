package com.ecommerce.order.client;

import com.ecommerce.order.dto.InventoryResponse;
import com.ecommerce.order.dto.ReservationRequest;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class InventoryClient {

    private final RestClient inventoryRestClient;

    public InventoryClient(
            @Qualifier("inventoryRestClient") RestClient inventoryRestClient) {

        this.inventoryRestClient = inventoryRestClient;
    }

    public InventoryResponse reserveStock(
            Long productId,
            UUID reservationId,
            Integer quantity) {

        ReservationRequest request = new ReservationRequest(reservationId, quantity);

        return inventoryRestClient.post()
                .uri("/api/inventory/{productId}/reserve", productId)
                .body(request)
                .retrieve()
                .body(InventoryResponse.class);
    }

    public InventoryResponse releaseStock(
            Long productId,
            UUID reservationId,
            Integer quantity) {

        ReservationRequest request = new ReservationRequest(reservationId, quantity);

        return inventoryRestClient.post()
                .uri("/api/inventory/{productId}/release", productId)
                .body(request)
                .retrieve()
                .body(InventoryResponse.class);
    }
}