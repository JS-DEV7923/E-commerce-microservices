package com.ecommerce.order.model;

public enum IdempotencyStatus {
    PROCESSING,
    COMPLETED,
    FAILED
}

// PROCESSING: the request has claimed the key and is being processed.

// COMPLETED: the order was successfully created.

// FAILED: the attempt failed and was not completed.