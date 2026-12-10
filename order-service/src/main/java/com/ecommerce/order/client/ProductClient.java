package com.ecommerce.order.client;

import com.ecommerce.order.dto.ProductResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import org.springframework.beans.factory.annotation.Qualifier;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import io.github.resilience4j.retry.annotation.Retry;

@Component
public class ProductClient {

    private final RestClient productRestClient;

    private ProductResponse getProductByIdFallback(
            Long productId,
            CallNotPermittedException ex) {

        throw ex;
    }

    public ProductClient(@Qualifier("productRestClient") RestClient productRestClient) {
        this.productRestClient = productRestClient;
    }

    @Retry(name = "productServiceRetry")
    @CircuitBreaker(name = "productService", fallbackMethod = "getProductByIdFallback")
    public ProductResponse getProductById(Long productId) {

        return productRestClient.get()
                .uri("/api/products/{id}", productId)
                .retrieve()
                .body(ProductResponse.class);
    }
}