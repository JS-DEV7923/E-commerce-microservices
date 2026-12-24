
package com.ecommerce.order.service;

import com.ecommerce.order.client.InventoryClient;
import com.ecommerce.order.client.PaymentClient;
import com.ecommerce.order.client.ProductClient;
import com.ecommerce.order.dto.PaymentRequest;
import com.ecommerce.order.dto.PaymentResponse;
import com.ecommerce.order.dto.ProductResponse;
import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.model.IdempotencyStatus;
import com.ecommerce.order.model.Order;

import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import io.github.resilience4j.ratelimiter.RequestNotPermitted;

@Service
public class SagaRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(SagaRecoveryService.class);

    private final IdempotencyService idempotencyService;
    private final ProductClient productClient;
    private final InventoryClient inventoryClient;
    private final PaymentClient paymentClient;
    private final String paymentCurrency;

    public SagaRecoveryService(
            IdempotencyService idempotencyService,
            ProductClient productClient,
            InventoryClient inventoryClient,
            PaymentClient paymentClient,
            @Value("${orders.payment.currency:INR}") String paymentCurrency) {

        this.idempotencyService = idempotencyService;
        this.productClient = productClient;
        this.inventoryClient = inventoryClient;
        this.paymentClient = paymentClient;
        this.paymentCurrency = paymentCurrency;
    }

    public void recoverStaleWorkflows(LocalDateTime cutoff) {

        List<IdempotencyRecord> records = idempotencyService.findRecoveryCandidates(cutoff);

        for (IdempotencyRecord record : records) {

            try {
                recover(record);
            } catch (RuntimeException ex) {
                // One failed workflow must not stop recovery of other records.
                log.error(
                        "Recovery failed for idempotency key: {}",
                        record.getIdempotencyKey(),
                        ex);
            }
        }
    }

    private void recover(IdempotencyRecord record) {

        switch (record.getStatus()) {

            case PROCESSING:
                recoverProcessing(record);
                break;

            case RESERVATION_PENDING:
                recoverReservation(record);
                break;

            case INVENTORY_RESERVED:
                recoverPaymentSaga(record);
                break;

            case PAYMENT_PENDING:
                recoverPaymentSaga(record);
                break;

            case PAYMENT_AUTHORIZED:
                recoverAuthorizedPayment(record);
                break;

            case COMPENSATION_PENDING:
                recoverCompensation(record);
                break;

            default:
                log.warn(
                        "Unexpected recovery status {} for key {}",
                        record.getStatus(),
                        record.getIdempotencyKey());
        }
    }

    private void recoverProcessing(IdempotencyRecord record) {

        if (record.getProductId() == null
                || record.getQuantity() == null) {
            throw new IllegalStateException(
                    "Cannot recover record without productId and quantity.");
        }

        // A previous attempt may already have saved the product snapshot.
        if (record.getProductName() == null
                || record.getUnitPrice() == null) {

            ProductResponse product;

            try {
                product = productClient.getProductById(
                        record.getProductId());

            } catch (RequestNotPermitted ex) {

                // RateLimiter rejected the call before it reached Product Service.
                // Preserve PROCESSING and retry in a future recovery cycle.

                log.warn(
                        "Rate limit prevented product recovery for key {}. "
                                + "Will retry in a future recovery cycle.",
                        record.getIdempotencyKey());

                return;

            } catch (RestClientResponseException ex) {

                if (ex.getStatusCode().is4xxClientError()) {
                    idempotencyService.markFailed(record.getId());
                }

                throw ex;
            }

            idempotencyService.saveProductSnapshot(
                    record.getId(),
                    product.name(),
                    product.price());
        }

        idempotencyService.markReservationPending(record.getId());

        log.info(
                "Product stage recovered for key {}",
                record.getIdempotencyKey());
    }

    private void recoverReservation(IdempotencyRecord record) {

        try {
            inventoryClient.reserveStock(
                    record.getProductId(),
                    record.getReservationId(),
                    record.getQuantity());

        } catch (RestClientResponseException ex) {

            if (ex.getStatusCode().is4xxClientError()) {
                idempotencyService.markFailed(record.getId());
            }

            // Timeouts and server errors remain RESERVATION_PENDING.
            throw ex;
        }

        idempotencyService.markInventoryReserved(record.getId());

        log.info(
                "Inventory reservation recovered for key {}",
                record.getIdempotencyKey());
    }

    private void recoverPaymentSaga(IdempotencyRecord record) {

        if (record.getProductName() == null
                || record.getUnitPrice() == null) {
            throw new IllegalStateException(
                    "Cannot create order without persisted product snapshot.");
        }

        BigDecimal totalPrice = record.getUnitPrice().multiply(
                BigDecimal.valueOf(record.getQuantity()));

        if (record.getOrderId() == null) {
            Order order = new Order(
                    record.getProductId(),
                    record.getProductName(),
                    record.getUnitPrice(),
                    record.getQuantity(),
                    totalPrice,
                    record.getIdempotencyKey());

            Order pendingOrder = idempotencyService.createPendingOrder(
                    record.getId(),
                    order);

            // The input record was loaded before createPendingOrder committed.
            // Keep the newly generated order ID available for this recovery pass.
            record.setOrderId(pendingOrder.getId());
        }

        continuePayment(record, totalPrice);
    }

    private void continuePayment(
            IdempotencyRecord record,
            BigDecimal totalPrice) {

        try {
            PaymentResponse payment;

            if (record.getPaymentId() == null) {
                payment = paymentClient.createPayment(
                        new PaymentRequest(
                                record.getOrderId(),
                                totalPrice,
                                paymentCurrency),
                        record.getIdempotencyKey() + ":payment-create");

                idempotencyService.savePaymentId(
                        record.getId(),
                        payment.id());
            } else {
                // A previous authorization request may have reached Payment
                // Service even if the original HTTP call timed out.
                payment = paymentClient.getPayment(record.getPaymentId());
            }

            if ("AUTHORIZED".equals(payment.status())) {
                confirmAuthorizedPayment(record);
                return;
            }

            if ("FAILED".equals(payment.status())) {
                compensatePaymentFailure(record);
                return;
            }

            if (!"INITIATED".equals(payment.status())) {
                throw new IllegalStateException(
                        "Cannot recover payment " + payment.id()
                                + " from status: " + payment.status());
            }

            PaymentResponse authorizedPayment = paymentClient.authorizePayment(
                    payment.id(),
                    record.getIdempotencyKey() + ":payment-authorize");

            if (!"AUTHORIZED".equals(authorizedPayment.status())) {
                compensatePaymentFailure(record);
                return;
            }

            confirmAuthorizedPayment(record);

        } catch (RestClientResponseException ex) {

            if (ex.getStatusCode().is4xxClientError()) {
                // A payment 4xx is definitive; release the reservation.
                compensatePaymentFailure(record);
                return;
            }

            // A timeout or 5xx is ambiguous. Keep the payment pending and let
            // the next recovery cycle inspect Payment Service again.
            throw ex;
        }
    }

    private void recoverAuthorizedPayment(IdempotencyRecord record) {
        idempotencyService.confirmOrder(record.getId());

        log.info(
                "Authorized payment recovery completed for key {}",
                record.getIdempotencyKey());
    }

    private void confirmAuthorizedPayment(IdempotencyRecord record) {
        idempotencyService.markPaymentAuthorized(record.getId());
        idempotencyService.confirmOrder(record.getId());

        log.info(
                "Payment Saga recovery completed for key {}",
                record.getIdempotencyKey());
    }

    private void compensatePaymentFailure(IdempotencyRecord record) {
        idempotencyService.cancelOrderForPaymentFailure(record.getId());
        recoverCompensation(record);
    }

    private void recoverCompensation(IdempotencyRecord record) {

        inventoryClient.releaseStock(
                record.getProductId(),
                record.getReservationId(),
                record.getQuantity());

        idempotencyService.markCompensated(record.getId());

        log.info(
                "Inventory compensation recovered for key {}",
                record.getIdempotencyKey());
    }
}
