package com.ecommerce.payment.repository;

import com.ecommerce.payment.model.PaymentOperation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PaymentOperationRepository
        extends JpaRepository<PaymentOperation, UUID> {

    Optional<PaymentOperation> findByIdempotencyKey(String idempotencyKey);
}
