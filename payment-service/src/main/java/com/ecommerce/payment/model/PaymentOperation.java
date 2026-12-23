package com.ecommerce.payment.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "payment_operations",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payment_operation_idempotency_key",
                columnNames = "idempotency_key"
        )
)
public class PaymentOperation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, length = 255)
    private String idempotencyKey;

    @Column(nullable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentOperationType operationType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentOperationStatus status;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected PaymentOperation() {
    }

    public PaymentOperation(
            String idempotencyKey,
            String requestHash,
            PaymentOperationType operationType
    ) {
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.operationType = operationType;
        this.status = PaymentOperationStatus.PROCESSING;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void updateTimestamp() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public PaymentOperationType getOperationType() {
        return operationType;
    }

    public PaymentOperationStatus getStatus() {
        return status;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public void complete(UUID paymentId) {
        this.paymentId = paymentId;
        this.status = PaymentOperationStatus.COMPLETED;
    }

    public void fail() {
        this.status = PaymentOperationStatus.FAILED;
    }
}
