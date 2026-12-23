# Payment Service

## Current scope

Payment Service runs locally on port `8084` and owns the `payment_db` PostgreSQL database. It currently provides a provider-independent payment lifecycle:

```text
INITIATED -> AUTHORIZED -> CAPTURED -> REFUNDED
```

The service does not yet call a real or simulated payment provider, and Order Service does not yet invoke it.

## Endpoints

| Method | Endpoint | Purpose | Required idempotency key |
|---|---|---|---|
| `POST` | `/api/payments` | Create an initiated payment | Yes |
| `GET` | `/api/payments/{paymentId}` | Retrieve a payment | No |
| `POST` | `/api/payments/{paymentId}/authorize` | Move `INITIATED` to `AUTHORIZED` | Yes |
| `POST` | `/api/payments/{paymentId}/capture` | Move `AUTHORIZED` to `CAPTURED` | Yes |
| `POST` | `/api/payments/{paymentId}/refund` | Move `CAPTURED` to `REFUNDED` | Yes |

The `Idempotency-Key` must be non-empty and no longer than 255 characters. Use a different key for each logical operation.

## Create a payment

```bash
curl -i -X POST http://localhost:8084/api/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: payment-create-demo-001' \
  -d '{
    "orderId": "22222222-2222-4222-8222-222222222222",
    "amount": 500.00,
    "currency": "INR"
  }'
```

The request is valid when `orderId` is a UUID, `amount` is positive with at most two decimal places, and `currency` is a three-letter uppercase code.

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

Invalid state transitions return `409 Conflict`. For example, attempting to capture an already refunded payment is rejected.
