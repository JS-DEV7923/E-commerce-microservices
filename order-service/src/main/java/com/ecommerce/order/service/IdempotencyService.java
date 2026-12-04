package com.ecommerce.order.service;

import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.repository.IdempotencyRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class IdempotencyService {

    private final IdempotencyRepository idempotencyRepository;

    public IdempotencyService(
            IdempotencyRepository idempotencyRepository) {
        this.idempotencyRepository = idempotencyRepository;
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
}