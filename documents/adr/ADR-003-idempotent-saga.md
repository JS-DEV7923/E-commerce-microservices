# ADR-003: Durable Idempotency and Compensating Saga

## Status

Accepted and implemented for order creation.

## Context

Order creation spans the Order, Product and Inventory services. A request can fail after inventory has changed but before the Order Service knows whether its local transaction committed. Retrying blindly could create duplicate orders or deduct stock twice.

## Decision

The Order Service stores an idempotency record before performing downstream work. The record includes a request hash and a generated reservation UUID. Workflow state is persisted after each important stage.

Inventory treats the reservation UUID as an idempotent operation identity. If local order creation fails after reservation, the Order Service releases the same reservation.

A scheduled recovery worker retries stale workflows based on durable state.

## Consequences

Positive:

- Client retries do not create duplicate orders.
- Inventory retries do not deduct stock twice.
- Ambiguous failures can be retried safely.
- Compensation is explicit and observable.

Trade-offs:

- More database state and workflow code.
- The system must define safe state transitions.
- Recovery must handle partial failures and remain idempotent.

This decision is the primary constraint for Payment Service integration.
