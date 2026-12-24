package com.ecommerce.order.client;

import com.ecommerce.order.dto.PaymentRequest;
import com.ecommerce.order.dto.PaymentResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

@Component
public class PaymentClient {

    private final RestClient paymentRestClient;

    public PaymentClient(
            @Qualifier("paymentRestClient") RestClient paymentRestClient) {
        this.paymentRestClient = paymentRestClient;
    }

    private PaymentResponse createPaymentFallback(
            PaymentRequest request,
            String idempotencyKey,
            CallNotPermittedException ex) {
        throw ex;
    }

    private PaymentResponse authorizePaymentFallback(
            UUID paymentId,
            String idempotencyKey,
            CallNotPermittedException ex) {
        throw ex;
    }

    private PaymentResponse getPaymentFallback(
            UUID paymentId,
            CallNotPermittedException ex) {
        throw ex;
    }

    @Retry(name = "paymentServiceRetry")
    @CircuitBreaker(name = "paymentService", fallbackMethod = "createPaymentFallback")
    public PaymentResponse createPayment(
            PaymentRequest request,
            String idempotencyKey) {

        return paymentRestClient.post()
                .uri("/api/payments")
                .header("Idempotency-Key", idempotencyKey)
                .body(request)
                .retrieve()
                .body(PaymentResponse.class);
    }

    @Retry(name = "paymentServiceRetry")
    @CircuitBreaker(name = "paymentService", fallbackMethod = "authorizePaymentFallback")
    public PaymentResponse authorizePayment(
            UUID paymentId,
            String idempotencyKey) {

        return paymentRestClient.post()
                .uri("/api/payments/{paymentId}/authorize", paymentId)
                .header("Idempotency-Key", idempotencyKey)
                .retrieve()
                .body(PaymentResponse.class);
    }

    @Retry(name = "paymentServiceRetry")
    @CircuitBreaker(name = "paymentService", fallbackMethod = "getPaymentFallback")
    public PaymentResponse getPayment(UUID paymentId) {

        return paymentRestClient.get()
                .uri("/api/payments/{paymentId}", paymentId)
                .retrieve()
                .body(PaymentResponse.class);
    }
}
