# Payment Service

## Current scope

Payment Service runs locally on port `8084` through the root Docker Compose stack and owns the `payment_db` PostgreSQL database. It currently provides a payment lifecycle backed by a configurable simulated provider:

```text
INITIATED -> AUTHORIZED -> CAPTURED -> REFUNDED
```

The service uses the simulated provider for local authorization experiments. The Compose container connects to `payment-db` on the internal Compose network; host-side clients use `http://localhost:8084`.
Order Service now creates and authorizes a payment as part of its local Saga
workflow before confirming an order. If a payment call times out, the Order
Service keeps the Saga pending and its recovery worker checks the payment by
ID before deciding whether to confirm or compensate the order.

## Endpoints

| Method | Endpoint | Purpose | Required idempotency key |
|---|---|---|---|
| `POST` | `/api/payments` | Create an initiated payment | Yes |
| `GET` | `/api/payments/{paymentId}` | Retrieve a payment | No |
| `POST` | `/api/payments/{paymentId}/authorize` | Move `INITIATED` to `AUTHORIZED` | Yes |
| `POST` | `/api/payments/{paymentId}/capture` | Move `AUTHORIZED` to `CAPTURED` | Yes |
| `POST` | `/api/payments/{paymentId}/refund` | Move `CAPTURED` to `REFUNDED` | Yes |

The `Idempotency-Key` must be non-empty and no longer than 255 characters. Use a different key for each logical operation.

## Simulated provider

Authorization uses `SimulatedPaymentProvider` so the workflow can be exercised without real payment credentials or financial transactions. The default outcome is successful:

```bash
PAYMENT_PROVIDER_SIMULATION_OUTCOME=SUCCESS
```

To exercise a decline, restart the service with:

```bash
PAYMENT_PROVIDER_SIMULATION_OUTCOME=DECLINE
```

An approved authorization stores a simulated provider reference. A declined authorization moves the payment to `FAILED` and stores the failure reason. Repeating the same request with the same idempotency key replays the stored result.

## Create a payment

```bash
curl -i -X POST http://localhost:8084/api/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: payment-create-demo-001' \
  -d '{
    "orderId": 101,
    "amount": 500.00,
    "currency": "INR"
  }'
```

The request is valid when `orderId` is a numeric Order Service ID, `amount` is positive with at most two decimal places, and `currency` is a three-letter uppercase code.

## Idempotency behavior

Repeating the exact request with the same key returns the original payment instead of creating a duplicate. Reusing a key with a different request body or operation type returns `409 Conflict`.

Each completed operation is recorded in `payment_operations` with its request hash, operation type, status and associated payment ID.

## Lifecycle examples

Replace `PAYMENT_ID` with the ID returned from the create request:

```bash
curl -i -X POST http://localhost:8084/api/payments/PAYMENT_ID/authorize \
  -H 'Idempotency-Key: payment-authorize-demo-001'

curl -i -X POST http://localhost:8084/api/payments/PAYMENT_ID/capture \
  -H 'Idempotency-Key: payment-capture-demo-001'

curl -i -X POST http://localhost:8084/api/payments/PAYMENT_ID/refund \
  -H 'Idempotency-Key: payment-refund-demo-001'
```

Invalid state transitions return `409 Conflict`. For example, attempting to authorize a `FAILED` payment or capture an already refunded payment is rejected.
