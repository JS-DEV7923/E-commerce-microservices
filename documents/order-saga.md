# Order Saga, Payment, Idempotency and Recovery

## 1. Purpose

The current Order Service coordinates a distributed order workflow across three independent databases. Because there is no single transaction spanning all services, the system uses a Saga-style orchestration flow with durable workflow state and compensation.

## 2. Successful order flow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant O as Order Service
    participant OD as Order DB
    participant P as Product Service
    participant PD as Product DB
    participant I as Inventory Service
    participant ID as Inventory DB
    participant Pay as Payment Service
    participant PayD as Payment DB

    C->>O: POST /api/orders + Idempotency-Key
    O->>OD: Claim key, hash request, create reservation UUID
    O->>P: GET /api/products/{productId}
    P->>PD: Read product
    PD-->>P: Product name and price
    P-->>O: Product snapshot
    O->>OD: Save snapshot, status PROCESSING -> RESERVATION_PENDING
    O->>I: POST /api/inventory/{productId}/reserve
    I->>ID: Lock inventory row
    I->>ID: Deduct stock and save reservation
    ID-->>I: Reservation committed
    I-->>O: Reservation response
    O->>OD: Status RESERVATION_PENDING -> INVENTORY_RESERVED
    O->>OD: Insert pending order, status PAYMENT_PENDING
    O->>Pay: POST /api/payments with :payment-create key
    Pay->>PayD: Persist INITIATED payment
    Pay-->>O: Payment ID
    O->>Pay: POST /authorize with :payment-authorize key
    Pay->>PayD: Persist AUTHORIZED or FAILED result
    Pay-->>O: Payment result
    alt Authorized
        O->>OD: Attach payment ID, mark order CONFIRMED
        O->>OD: Mark idempotency COMPLETED
        O-->>C: HTTP 201 confirmed order
    else Declined
        O->>OD: Mark order CANCELLED, status COMPENSATION_PENDING
        O->>I: POST /release with original reservation UUID
        I->>ID: Restore stock and mark reservation RELEASED
        O->>OD: Mark idempotency COMPENSATED
        O-->>C: HTTP 409 cancelled order
    end
```

## 3. Idempotency model

Order creation requires the `Idempotency-Key` header. The Order Service stores:

- The key.
- A SHA-256 request hash.
- A generated reservation UUID.
- Product and quantity.
- A product name and price snapshot.
- The related order ID after completion.
- The workflow status and timestamps.

The database enforces uniqueness for both `idempotency_key` and `reservation_id`.

### Replay behavior

| Condition | Behavior |
|---|---|
| New key | Start a new workflow |
| Same key and same request, completed | Return the existing order |
| Same key and different request | HTTP 409 conflict |
| Same key, workflow still active | HTTP 409 conflict; recovery owns the workflow |
| Same key, failed or compensated | HTTP 409 conflict; caller must use a new key |

The key identifies one logical operation. A client retry must reuse the same key.

## 4. Durable workflow states

```mermaid
stateDiagram-v2
    [*] --> PROCESSING: claim idempotency key
    PROCESSING --> RESERVATION_PENDING: product snapshot saved
    RESERVATION_PENDING --> INVENTORY_RESERVED: stock reservation succeeds
    INVENTORY_RESERVED --> PAYMENT_PENDING: pending order commits
    PAYMENT_PENDING --> PAYMENT_AUTHORIZED: payment authorized
    PAYMENT_AUTHORIZED --> COMPLETED: order confirmed
    PAYMENT_PENDING --> COMPENSATION_PENDING: payment definitively fails
    COMPENSATION_PENDING --> COMPENSATED: stock release succeeds

    PROCESSING --> FAILED: definitive product failure
    RESERVATION_PENDING --> FAILED: definitive inventory rejection
    PAYMENT_PENDING --> PAYMENT_PENDING: payment timeout or 5xx
```

`PROCESSING`, `RESERVATION_PENDING`, `INVENTORY_RESERVED`, `PAYMENT_PENDING`,
`PAYMENT_AUTHORIZED` and `COMPENSATION_PENDING` are recovery candidates when
they become stale.

## 5. Failure and compensation behavior

| Failure point | Durable state | Action |
|---|---|---|
| Product returns a definitive 4xx | `FAILED` | Stop; no stock was reserved |
| Product times out or returns 5xx | `PROCESSING` | Leave for recovery |
| Inventory returns a definitive 4xx | `FAILED` | Stop; reservation was rejected |
| Inventory times out after an ambiguous call | `RESERVATION_PENDING` | Retry using the same reservation UUID |
| Pending order transaction succeeds | `PAYMENT_PENDING` | Call Payment Service with deterministic operation keys |
| Payment is authorized | `PAYMENT_AUTHORIZED` | Attach payment and confirm the order |
| Payment returns a definitive decline | `COMPENSATION_PENDING` | Cancel the order and release stock |
| Payment times out or returns 5xx | `PAYMENT_PENDING` | Keep stock reserved and inspect payment during recovery |
| Order or payment state is uncertain | Read durable state | Never release stock blindly |
| Compensation succeeds | `COMPENSATED` | Workflow is terminal |
| Compensation fails | `COMPENSATION_PENDING` | Recovery retries later |

The Inventory Service also protects its own side effects. Repeating a reservation with the same reservation ID does not deduct stock twice. Repeating a release does not add stock twice.

## 6. Recovery scheduler

The Order Service scheduler runs with:

```properties
saga.recovery.interval-ms=15000
saga.recovery.stale-threshold-seconds=60
```

Every cycle it loads up to 100 stale records and attempts to resume them. One failed recovery attempt is logged and does not prevent other records from being processed.

## 7. Resilience policies

The Order Service currently applies:

- Retry for selected network and downstream server failures.
- Circuit breakers for Product and Inventory calls.
- A semaphore bulkhead for Product calls.
- A rate limiter for Product calls.
- Retry and circuit-breaker protection for Payment calls.
- Connect timeout of 2 seconds.
- Read timeout of 5 seconds.

The REST clients do not retry definitive business failures such as insufficient stock or a payment decline.

## 8. Important current limitation

The current Saga authorizes payments before confirming orders. Capture and refund
are available as direct Payment Service operations but are not yet orchestrated
by Order Service. Asynchronous messaging and a transactional outbox are also
future work.
