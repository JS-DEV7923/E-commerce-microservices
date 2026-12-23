package com.ecommerce.payment.service;

import com.ecommerce.payment.model.PaymentOperation;
import com.ecommerce.payment.model.PaymentOperationType;
import com.ecommerce.payment.repository.PaymentOperationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentIdempotencyService {

    private final PaymentOperationRepository paymentOperationRepository;

    public PaymentIdempotencyService(
            PaymentOperationRepository paymentOperationRepository
    ) {
        this.paymentOperationRepository = paymentOperationRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentOperation claim(
            String idempotencyKey,
            String requestHash,
            PaymentOperationType operationType
    ) {
        PaymentOperation operation = new PaymentOperation(
                idempotencyKey,
                requestHash,
                operationType);

        return paymentOperationRepository.saveAndFlush(operation);
    }

    @Transactional(readOnly = true)
    public Optional<PaymentOperation> findByKey(String idempotencyKey) {
        return paymentOperationRepository.findByIdempotencyKey(idempotencyKey);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(UUID operationId, UUID paymentId) {
        PaymentOperation operation = getOperation(operationId);
        operation.complete(paymentId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(UUID operationId) {
        PaymentOperation operation = getOperation(operationId);
        operation.fail();
    }

    private PaymentOperation getOperation(UUID operationId) {
        return paymentOperationRepository.findById(operationId)
                .orElseThrow(() -> new IllegalStateException(
                        "Payment operation not found: " + operationId));
    }
}
