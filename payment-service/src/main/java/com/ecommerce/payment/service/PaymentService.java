package com.ecommerce.payment.service;

import com.ecommerce.payment.dto.CreatePaymentRequest;
import com.ecommerce.payment.dto.PaymentResponse;
import com.ecommerce.payment.exception.IdempotencyConflictException;
import com.ecommerce.payment.exception.InvalidPaymentStateException;
import com.ecommerce.payment.exception.PaymentNotFoundException;
import com.ecommerce.payment.model.Payment;
import com.ecommerce.payment.model.PaymentOperation;
import com.ecommerce.payment.model.PaymentOperationStatus;
import com.ecommerce.payment.model.PaymentOperationType;
import com.ecommerce.payment.model.PaymentStatus;
import com.ecommerce.payment.repository.PaymentRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentIdempotencyService idempotencyService;
    private final PaymentProvider paymentProvider;

    public PaymentService(
            PaymentRepository paymentRepository,
            PaymentIdempotencyService idempotencyService,
            PaymentProvider paymentProvider
    ) {
        this.paymentRepository = paymentRepository;
        this.idempotencyService = idempotencyService;
        this.paymentProvider = paymentProvider;
    }

    @Transactional
    public PaymentResponse createPayment(
            CreatePaymentRequest request,
            String idempotencyKey
    ) {
        PaymentOperation operation = claimOrReplay(
                idempotencyKey,
                RequestHashUtil.generateHash(request),
                PaymentOperationType.CREATE);

        if (operation.getStatus() == PaymentOperationStatus.COMPLETED) {
            return replay(operation);
        }

        try {
            Payment payment = new Payment(
                    request.orderId(),
                    request.amount(),
                    request.currency());

            Payment savedPayment = paymentRepository.save(payment);
            idempotencyService.complete(operation.getId(), savedPayment.getId());

            return PaymentResponse.from(savedPayment);
        } catch (RuntimeException ex) {
            idempotencyService.fail(operation.getId());
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public Optional<PaymentResponse> findPayment(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .map(PaymentResponse::from);
    }

    @Transactional
    public PaymentResponse authorizePayment(
            UUID paymentId,
            String idempotencyKey
    ) {
        return transition(
                paymentId,
                idempotencyKey,
                PaymentOperationType.AUTHORIZE,
                PaymentStatus.INITIATED,
                PaymentStatus.AUTHORIZED);
    }

    @Transactional
    public PaymentResponse capturePayment(
            UUID paymentId,
            String idempotencyKey
    ) {
        return transition(
                paymentId,
                idempotencyKey,
                PaymentOperationType.CAPTURE,
                PaymentStatus.AUTHORIZED,
                PaymentStatus.CAPTURED);
    }

    @Transactional
    public PaymentResponse refundPayment(
            UUID paymentId,
            String idempotencyKey
    ) {
        return transition(
                paymentId,
                idempotencyKey,
                PaymentOperationType.REFUND,
                PaymentStatus.CAPTURED,
                PaymentStatus.REFUNDED);
    }

    private PaymentResponse transition(
            UUID paymentId,
            String idempotencyKey,
            PaymentOperationType operationType,
            PaymentStatus expectedStatus,
            PaymentStatus nextStatus) {
        PaymentOperation operation = claimOrReplay(
                idempotencyKey,
                RequestHashUtil.generateHash(paymentId, operationType),
                operationType);

        if (operation.getStatus() == PaymentOperationStatus.COMPLETED) {
            return replay(operation);
        }

        try {
            Payment payment = paymentRepository.findById(paymentId)
                    .orElseThrow(() -> new PaymentNotFoundException(paymentId));

            if (payment.getStatus() != expectedStatus) {
                throw new InvalidPaymentStateException(
                        paymentId,
                        payment.getStatus(),
                        expectedStatus,
                        nextStatus);
            }

            if (operationType == PaymentOperationType.AUTHORIZE) {
                PaymentAuthorizationResult authorization =
                        paymentProvider.authorize(payment);

                if (authorization.approved()) {
                    payment.markAuthorized(authorization.providerReference());
                } else {
                    payment.markFailed(authorization.failureReason());
                }
            } else {
                payment.changeStatus(nextStatus);
            }

            idempotencyService.complete(operation.getId(), payment.getId());

            // The transaction tracks this loaded entity and persists the status change.
            return PaymentResponse.from(payment);
        } catch (RuntimeException ex) {
            idempotencyService.fail(operation.getId());
            throw ex;
        }
    }

    private PaymentOperation claimOrReplay(
            String idempotencyKey,
            String requestHash,
            PaymentOperationType operationType
    ) {
        Optional<PaymentOperation> existing =
                idempotencyService.findByKey(idempotencyKey);

        if (existing.isPresent()) {
            return validateExisting(existing.get(), requestHash, operationType);
        }

        try {
            return idempotencyService.claim(
                    idempotencyKey,
                    requestHash,
                    operationType);
        } catch (DataIntegrityViolationException ex) {
            PaymentOperation concurrentOperation = idempotencyService
                    .findByKey(idempotencyKey)
                    .orElseThrow(() -> ex);

            return validateExisting(
                    concurrentOperation,
                    requestHash,
                    operationType);
        }
    }

    private PaymentOperation validateExisting(
            PaymentOperation operation,
            String requestHash,
            PaymentOperationType operationType
    ) {
        if (!operation.getRequestHash().equals(requestHash)
                || operation.getOperationType() != operationType) {
            throw new IdempotencyConflictException(
                    "Idempotency-Key was used with a different request.");
        }

        if (operation.getStatus() == PaymentOperationStatus.COMPLETED) {
            return operation;
        }

        throw new IdempotencyConflictException(
                "This payment operation is already in progress or has failed. "
                        + "Use a new Idempotency-Key.");
    }

    private PaymentResponse replay(PaymentOperation operation) {
        UUID paymentId = operation.getPaymentId();

        if (paymentId == null) {
            throw new IllegalStateException(
                    "Completed payment operation has no payment ID.");
        }

        return paymentRepository.findById(paymentId)
                .map(PaymentResponse::from)
                .orElseThrow(() -> new IllegalStateException(
                        "Completed payment operation has no matching payment."));
    }
}
