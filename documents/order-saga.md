# Order Saga, Idempotency and Recovery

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
    O->>OD: Insert order and mark idempotency COMPLETED
    OD-->>O: Order committed
    O-->>C: HTTP 201 order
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
    INVENTORY_RESERVED --> COMPLETED: order transaction commits
    INVENTORY_RESERVED --> COMPENSATION_PENDING: order persistence fails
    COMPENSATION_PENDING --> COMPENSATED: stock release succeeds

    PROCESSING --> FAILED: definitive product failure
    RESERVATION_PENDING --> FAILED: definitive inventory rejection
```

`PROCESSING`, `RESERVATION_PENDING`, `INVENTORY_RESERVED` and `COMPENSATION_PENDING` are recovery candidates when they become stale.

## 5. Failure and compensation behavior

| Failure point | Durable state | Action |
|---|---|---|
| Product returns a definitive 4xx | `FAILED` | Stop; no stock was reserved |
| Product times out or returns 5xx | `PROCESSING` | Leave for recovery |
| Inventory returns a definitive 4xx | `FAILED` | Stop; reservation was rejected |
| Inventory times out after an ambiguous call | `RESERVATION_PENDING` | Retry using the same reservation UUID |
| Order transaction succeeds | `COMPLETED` | Return the order |
| Order transaction outcome is uncertain | Read durable state | Never release stock blindly |
| Order definitely fails after reservation | `COMPENSATION_PENDING` | Release stock using the original reservation UUID |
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
- Connect timeout of 2 seconds.
- Read timeout of 5 seconds.

The REST client does not retry definitive business failures such as insufficient stock.

## 8. Important current limitation

The Saga completes the technical order-creation workflow, but the domain `OrderStatus` remains `PENDING` for newly created orders. The code does not yet transition orders to `CONFIRMED` or `CANCELLED`. Payment integration must define and implement those transitions deliberately.
