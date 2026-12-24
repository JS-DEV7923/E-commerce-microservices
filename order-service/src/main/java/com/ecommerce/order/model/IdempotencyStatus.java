package com.ecommerce.order.model;

public enum IdempotencyStatus {

    PROCESSING,

    RESERVATION_PENDING,

    INVENTORY_RESERVED,

    PAYMENT_PENDING,

    PAYMENT_AUTHORIZED,

    COMPENSATION_PENDING,

    COMPENSATED,

    COMPLETED,

    FAILED
}

// PROCESSING: the request has claimed the key and is being processed.

// COMPLETED: the order was successfully created.

// FAILED: the attempt failed and was not completed.
