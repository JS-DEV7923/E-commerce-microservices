package com.ecommerce.order.service;

import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.repository.IdempotencyRepository;

import com.ecommerce.order.model.IdempotencyStatus;
import com.ecommerce.order.repository.OrderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.List;

import com.ecommerce.order.model.Order;
import com.ecommerce.order.model.OrderStatus;

@Service
public class IdempotencyService {

    private final IdempotencyRepository idempotencyRepository;
    private final OrderRepository orderRepository;

    private IdempotencyRecord getRecord(Long recordId) {

        return idempotencyRepository.findById(recordId)
                .orElseThrow(() -> new RuntimeException(
                        "Idempotency record not found: " + recordId));
    }

    private void requireStatus(
            IdempotencyRecord record,
            IdempotencyStatus expectedStatus) {

        if (record.getStatus() != expectedStatus) {
            throw new IllegalStateException(
                    "Invalid Saga transition. Expected: "
                            + expectedStatus
                            + ", Current: "
                            + record.getStatus());
        }
    }

    public IdempotencyService(
            IdempotencyRepository idempotencyRepository,
            OrderRepository orderRepository) {

        this.idempotencyRepository = idempotencyRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public IdempotencyRecord claim(
            String key,
            String requestHash,
            Long productId,
            Integer quantity) {

        IdempotencyRecord record = new IdempotencyRecord(
                key,
                requestHash,
                UUID.randomUUID(),
                productId,
                quantity);

        return idempotencyRepository.saveAndFlush(record);
    }

    @Transactional(readOnly = true)
    public Optional<IdempotencyRecord> findByKey(String key) {
        return idempotencyRepository.findByIdempotencyKey(key);
    }

    @Transactional
    public void markFailed(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        if (record.getStatus() != IdempotencyStatus.PROCESSING
                && record.getStatus() != IdempotencyStatus.RESERVATION_PENDING) {

            throw new IllegalStateException(
                    "Cannot mark workflow as FAILED from status: "
                            + record.getStatus());
        }

        record.setStatus(IdempotencyStatus.FAILED);
    }

    @Transactional
    public Order completeOrder(Long recordId, Order order) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.INVENTORY_RESERVED);

        Order savedOrder = orderRepository.save(order);

        record.setOrderId(savedOrder.getId());
        record.setStatus(IdempotencyStatus.COMPLETED);

        return savedOrder;
    }

    @Transactional
    public void saveProductSnapshot(
            Long recordId,
            String productName,
            BigDecimal unitPrice) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.PROCESSING);

        record.setProductName(productName);
        record.setUnitPrice(unitPrice);
    }

    @Transactional
    public void markReservationPending(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.PROCESSING);

        record.setStatus(IdempotencyStatus.RESERVATION_PENDING);
    }

    @Transactional
    public void markInventoryReserved(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.RESERVATION_PENDING);

        record.setStatus(IdempotencyStatus.INVENTORY_RESERVED);
    }

    @Transactional
    public void markPaymentPending(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.INVENTORY_RESERVED);

        record.setStatus(IdempotencyStatus.PAYMENT_PENDING);
    }

    @Transactional
    public void savePaymentId(Long recordId, UUID paymentId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.PAYMENT_PENDING);

        record.setPaymentId(paymentId);
    }

    @Transactional
    public void markPaymentAuthorized(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.PAYMENT_PENDING);

        record.setStatus(IdempotencyStatus.PAYMENT_AUTHORIZED);
    }

    @Transactional
    public Order createPendingOrder(Long recordId, Order order) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.INVENTORY_RESERVED);

        Order savedOrder = orderRepository.save(order);

        record.setOrderId(savedOrder.getId());
        record.setStatus(IdempotencyStatus.PAYMENT_PENDING);

        return savedOrder;
    }

    @Transactional
    public Order confirmOrder(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.PAYMENT_AUTHORIZED);

        Order order = orderRepository.findById(record.getOrderId())
                .orElseThrow(() -> new IllegalStateException(
                        "Pending order not found: " + record.getOrderId()));

        order.attachPayment(record.getPaymentId());
        order.setStatus(OrderStatus.CONFIRMED);
        record.setStatus(IdempotencyStatus.COMPLETED);

        return order;
    }

    @Transactional
    public Order cancelOrderForPaymentFailure(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        if (record.getStatus() != IdempotencyStatus.PAYMENT_PENDING) {
            throw new IllegalStateException(
                    "Cannot cancel order for payment failure from status: "
                            + record.getStatus());
        }

        Order order = orderRepository.findById(record.getOrderId())
                .orElseThrow(() -> new IllegalStateException(
                        "Pending order not found: " + record.getOrderId()));

        order.attachPayment(record.getPaymentId());
        order.setStatus(OrderStatus.CANCELLED);
        record.setStatus(IdempotencyStatus.COMPENSATION_PENDING);

        return order;
    }

    @Transactional
    public void markCompensationPending(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.INVENTORY_RESERVED);

        record.setStatus(IdempotencyStatus.COMPENSATION_PENDING);
    }

    @Transactional
    public void markCompensated(Long recordId) {

        IdempotencyRecord record = getRecord(recordId);

        requireStatus(record, IdempotencyStatus.COMPENSATION_PENDING);

        record.setStatus(IdempotencyStatus.COMPENSATED);
    }

    @Transactional(readOnly = true)
    public List<IdempotencyRecord> findRecoveryCandidates(
            LocalDateTime cutoff) {

        return idempotencyRepository
                .findTop100ByStatusInAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                        List.of(
                                IdempotencyStatus.PROCESSING,
                                IdempotencyStatus.RESERVATION_PENDING,
                                IdempotencyStatus.INVENTORY_RESERVED,
                                IdempotencyStatus.PAYMENT_PENDING,
                                IdempotencyStatus.PAYMENT_AUTHORIZED,
                                IdempotencyStatus.COMPENSATION_PENDING),
                        cutoff);
    }

}
