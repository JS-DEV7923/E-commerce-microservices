package com.ecommerce.order.client;

import com.ecommerce.order.dto.InventoryResponse;
import com.ecommerce.order.dto.ReservationRequest;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import io.github.resilience4j.retry.annotation.Retry;

@Component
public class InventoryClient {

    private final RestClient inventoryRestClient;

    private InventoryResponse reserveStockFallback(
            Long productId,
            UUID reservationId,
            Integer quantity,
            CallNotPermittedException ex) {

        throw ex;
    }

    private InventoryResponse releaseStockFallback(
            Long productId,
            UUID reservationId,
            Integer quantity,
            CallNotPermittedException ex) {

        throw ex;
    }

    public InventoryClient(
            @Qualifier("inventoryRestClient") RestClient inventoryRestClient) {

        this.inventoryRestClient = inventoryRestClient;
    }

    @Retry(name = "inventoryServiceRetry")
    @CircuitBreaker(name = "inventoryService", fallbackMethod = "reserveStockFallback")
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

    @Retry(name = "inventoryServiceRetry")
    @CircuitBreaker(name = "inventoryService", fallbackMethod = "releaseStockFallback")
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