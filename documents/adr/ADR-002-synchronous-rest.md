# ADR-002: Synchronous REST for Current Service Communication

## Status

Accepted and implemented for the current phase.

## Context

The first distributed workflow needs to be easy to observe and debug while the core domain boundaries are being learned. The system has only three services and a resource-constrained EC2 host.

## Decision

The Order Service calls Product Service and Inventory Service synchronously through Spring `RestClient`.

Resilience4j provides retry, circuit breaker, bulkhead and rate limiter behavior around selected calls.

## Consequences

Positive:

- Simple request flow.
- Easy local testing with curl and Postman.
- Direct response handling for the current order workflow.
- Failure behavior can be demonstrated before adding broker operations.

Trade-offs:

- Order latency depends on downstream services.
- The Order Service remains coupled to downstream availability.
- Ambiguous network failures require idempotency and recovery.

Future evolution may add asynchronous messaging, but it should be introduced after the payment workflow is stable.
