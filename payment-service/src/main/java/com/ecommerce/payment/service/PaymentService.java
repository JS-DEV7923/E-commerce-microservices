package com.ecommerce.payment.service;

import com.ecommerce.payment.dto.CreatePaymentRequest;
import com.ecommerce.payment.dto.PaymentResponse;
import com.ecommerce.payment.model.Payment;
import com.ecommerce.payment.model.PaymentStatus;
import com.ecommerce.payment.repository.PaymentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;

    public PaymentService(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    @Transactional
    public PaymentResponse createPayment(CreatePaymentRequest request) {
        Payment payment = new Payment(
                request.orderId(),
                request.amount(),
                request.currency());

        return PaymentResponse.from(paymentRepository.save(payment));
    }

    @Transactional(readOnly = true)
    public Optional<PaymentResponse> findPayment(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .map(PaymentResponse::from);
    }

    @Transactional
    public PaymentResponse authorizePayment(UUID paymentId) {
        return transition(
                paymentId,
                PaymentStatus.INITIATED,
                PaymentStatus.AUTHORIZED);
    }

    @Transactional
    public PaymentResponse capturePayment(UUID paymentId) {
        return transition(
                paymentId,
                PaymentStatus.AUTHORIZED,
                PaymentStatus.CAPTURED);
    }

    @Transactional
    public PaymentResponse refundPayment(UUID paymentId) {
        return transition(
                paymentId,
                PaymentStatus.CAPTURED,
                PaymentStatus.REFUNDED);
    }

    private PaymentResponse transition(
            UUID paymentId,
            PaymentStatus expectedStatus,
            PaymentStatus nextStatus) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Payment not found: " + paymentId));

        if (payment.getStatus() != expectedStatus) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment must be " + expectedStatus
                            + " before it can become " + nextStatus);
        }

        payment.changeStatus(nextStatus);

        // The transaction tracks this loaded entity and persists the status change.
        return PaymentResponse.from(payment);
    }
}
