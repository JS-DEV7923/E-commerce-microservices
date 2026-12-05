package com.ecommerce.order.service;

import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.repository.IdempotencyRepository;

import com.ecommerce.order.model.IdempotencyStatus;
import com.ecommerce.order.repository.OrderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

import com.ecommerce.order.model.Order;

@Service
public class IdempotencyService {

    private final IdempotencyRepository idempotencyRepository;
    private final OrderRepository orderRepository;

    public IdempotencyService(
            IdempotencyRepository idempotencyRepository,
            OrderRepository orderRepository) {

        this.idempotencyRepository = idempotencyRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public IdempotencyRecord claim(
            String key,
            String requestHash) {

        Optional<IdempotencyRecord> existing = idempotencyRepository.findByIdempotencyKey(key);

        if (existing.isPresent()) {
            return existing.get();
        }

        IdempotencyRecord record = new IdempotencyRecord(
                key,
                requestHash,
                UUID.randomUUID());

        return idempotencyRepository.saveAndFlush(record);
    }

    @Transactional(readOnly = true)
    public Optional<IdempotencyRecord> findByKey(String key) {
        return idempotencyRepository.findByIdempotencyKey(key);
    }

    @Transactional
    public void markCompleted(Long recordId, Long orderId) {
        IdempotencyRecord record = idempotencyRepository.findById(recordId)
                .orElseThrow();

        record.setOrderId(orderId);
        record.setStatus(
                com.ecommerce.order.model.IdempotencyStatus.COMPLETED);
    }

    @Transactional
    public void markFailed(Long recordId) {
        IdempotencyRecord record = idempotencyRepository.findById(recordId)
                .orElseThrow();

        record.setStatus(
                com.ecommerce.order.model.IdempotencyStatus.FAILED);
    }

    @Transactional
    public Order completeOrder(Long recordId, Order order) {

        Order savedOrder = orderRepository.save(order);

        IdempotencyRecord record = idempotencyRepository
                .findById(recordId)
                .orElseThrow();

        record.setOrderId(savedOrder.getId());
        record.setStatus(IdempotencyStatus.COMPLETED);

        return savedOrder;
    }
}