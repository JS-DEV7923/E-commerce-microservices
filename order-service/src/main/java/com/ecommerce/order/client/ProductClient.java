package com.ecommerce.order.client;

import com.ecommerce.order.dto.ProductResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import org.springframework.beans.factory.annotation.Qualifier;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import io.github.resilience4j.retry.annotation.Retry;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.bulkhead.Bulkhead;

import io.github.resilience4j.ratelimiter.annotation.RateLimiter;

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
    @Bulkhead(name = "productService", type = Bulkhead.Type.SEMAPHORE)
    @RateLimiter(name = "productServiceRateLimiter")
    public ProductResponse getProductById(Long productId) {
        // simulating slow response from product service to test bulkhead concurrency
        // limiter.
        /*
         * try {
         * Thread.sleep(3000);
         * } catch (InterruptedException e) {
         * Thread.currentThread().interrupt();
         * throw new RuntimeException("Product Service call interrupted", e);
         * }
         */

        return productRestClient.get()
                .uri("/api/products/{id}", productId)
                .retrieve()
                .body(ProductResponse.class);
    }
}