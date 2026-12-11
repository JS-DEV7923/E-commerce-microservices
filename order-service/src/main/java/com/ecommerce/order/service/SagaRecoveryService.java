
package com.ecommerce.order.service;

import com.ecommerce.order.client.InventoryClient;
import com.ecommerce.order.client.ProductClient;
import com.ecommerce.order.dto.ProductResponse;
import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.model.IdempotencyStatus;
import com.ecommerce.order.model.Order;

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

    public SagaRecoveryService(
            IdempotencyService idempotencyService,
            ProductClient productClient,
            InventoryClient inventoryClient) {

        this.idempotencyService = idempotencyService;
        this.productClient = productClient;
        this.inventoryClient = inventoryClient;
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
                recoverOrderCreation(record);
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

    private void recoverOrderCreation(IdempotencyRecord record) {

        if (record.getProductName() == null
                || record.getUnitPrice() == null) {
            throw new IllegalStateException(
                    "Cannot create order without persisted product snapshot.");
        }

        BigDecimal totalPrice = record.getUnitPrice().multiply(
                BigDecimal.valueOf(record.getQuantity()));

        Order order = new Order(
                record.getProductId(),
                record.getProductName(),
                record.getUnitPrice(),
                record.getQuantity(),
                totalPrice,
                record.getIdempotencyKey());

        try {
            idempotencyService.completeOrder(record.getId(), order);

            log.info(
                    "Order creation recovered for key {}",
                    record.getIdempotencyKey());

        } catch (RuntimeException orderException) {

            // Determine whether the completion transaction actually committed.
            IdempotencyRecord latestRecord;

            try {
                latestRecord = idempotencyService
                        .findByKey(record.getIdempotencyKey())
                        .orElseThrow(() -> new IllegalStateException(
                                "Idempotency record disappeared."));

            } catch (RuntimeException verificationException) {

                orderException.addSuppressed(verificationException);
                throw orderException;
            }

            // The order may have committed despite the exception.
            if (latestRecord.getStatus() == IdempotencyStatus.COMPLETED) {
                return;
            }

            // Compensate only when durable state confirms completion did not happen.
            if (latestRecord.getStatus() != IdempotencyStatus.INVENTORY_RESERVED) {
                throw orderException;
            }

            try {
                idempotencyService.markCompensationPending(
                        record.getId());

                recoverCompensation(latestRecord);

            } catch (RuntimeException compensationException) {

                orderException.addSuppressed(compensationException);
                throw orderException;
            }
        }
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
