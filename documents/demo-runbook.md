# Current Demonstration Runbook

## 1. Purpose

This runbook demonstrates the functionality that currently exists. The Payment Service lifecycle and configurable simulated-provider outcomes are available locally, but Order Service integration, shipping and notifications are not implemented yet.

Use a disposable product, inventory record and unique idempotency keys when running write operations.

## 2. Environment choices

### Local

```text
Product Service:   http://localhost:8081
Inventory Service: http://localhost:8082
Order Service:     http://localhost:8083
Payment Service:   http://localhost:8084
```

### AWS

```text
Public gateway: https://api.dev7923.xyz
```

## 3. Pre-flight checks

```bash
curl -fsS http://localhost:8081/actuator/health
curl -fsS http://localhost:8082/actuator/health
curl -fsS http://localhost:8083/actuator/health
curl -fsS http://localhost:8084/actuator/health
```

All four local services should return status `UP`.

## 4. Product and inventory setup

Create a product:

```bash
curl -i -X POST http://localhost:8081/api/products \
  -H 'Content-Type: application/json' \
  -d '{"name":"Demo Keyboard","price":4500.00}'
```

Record the returned product ID as `PRODUCT_ID`.

Create inventory for that product:

```bash
curl -i -X POST http://localhost:8082/api/inventory \
  -H 'Content-Type: application/json' \
  -d '{"productId":PRODUCT_ID,"availableQuantity":10}'
```

Replace `PRODUCT_ID` with the numeric value before running the command.

## 5. Create an order

```bash
curl -i -X POST http://localhost:8083/api/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-order-001' \
  -d '{"productId":PRODUCT_ID,"quantity":2}'
```

Expected result:

- HTTP `201 Created`.
- An order with a calculated `totalPrice`.
- The order status is `CONFIRMED` after payment authorization.
- The response contains a non-null `paymentId`.
- Inventory decreases from 10 to 8.

If the simulated provider is configured to decline authorization, the same
endpoint returns HTTP `409 Conflict`, with an order whose status is
`CANCELLED`. The Saga releases the inventory reservation in that case.

## 6. Prove idempotency

Repeat the exact same request, including the same idempotency key:

```bash
curl -i -X POST http://localhost:8083/api/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-order-001' \
  -d '{"productId":PRODUCT_ID,"quantity":2}'
```

The service must not create a second order or deduct another two units of stock.

Now reuse the same key with a different quantity:

```bash
curl -i -X POST http://localhost:8083/api/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-order-001' \
  -d '{"productId":PRODUCT_ID,"quantity":3}'
```

Expected result: HTTP `409 Conflict` because the key belongs to a different request hash.

## 7. Demonstrate the Payment Service lifecycle

Payment Service currently exposes a local lifecycle backed by a configurable simulated provider. Every write operation requires its own `Idempotency-Key`.

Create a payment:

```bash
curl -i -X POST http://localhost:8084/api/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-payment-create-001' \
  -d '{"orderId":101,"amount":1250.00,"currency":"INR"}'
```

Record the returned payment ID as `PAYMENT_ID`, then run the lifecycle operations:

```bash
curl -i -X POST http://localhost:8084/api/payments/PAYMENT_ID/authorize \
  -H 'Idempotency-Key: demo-payment-authorize-001'

curl -i -X POST http://localhost:8084/api/payments/PAYMENT_ID/capture \
  -H 'Idempotency-Key: demo-payment-capture-001'

curl -i -X POST http://localhost:8084/api/payments/PAYMENT_ID/refund \
  -H 'Idempotency-Key: demo-payment-refund-001'
```

Repeat any one of these requests with the same key to verify an idempotent replay. The final payment status should be `REFUNDED`.

To test a simulated decline, restart Payment Service with `PAYMENT_PROVIDER_SIMULATION_OUTCOME=DECLINE`, create a new payment, and call its authorization endpoint. The response should contain `status: "FAILED"` and a `failureReason`. Repeating the same authorization request with the same key should replay the failed result.

## 8. Demonstrate direct compensation

Use the reservation ID from a controlled inventory test and call:

```bash
curl -i -X POST http://localhost:8082/api/inventory/PRODUCT_ID/release \
  -H 'Content-Type: application/json' \
  -d '{"reservationId":"RESERVATION_UUID","quantity":2}'
```

The original reservation ID and quantity must be used. Repeating the release must not add stock twice.

## 9. Demonstrate operational resilience

The repository contains test scripts and the Order Service has configured handling for:

- Downstream timeouts.
- Circuit-breaker rejection.
- Bulkhead rejection.
- Rate-limiter rejection.
- Stale Saga recovery.

Run failure demonstrations only in a disposable environment and use unique idempotency keys. Do not run load or write tests against the public production gateway without explicit approval.

## 10. Public HTTPS demonstration

```bash
curl -i https://api.dev7923.xyz/
curl -i https://api.dev7923.xyz/api/products
curl -i https://api.dev7923.xyz/api/inventory
```

The gateway should return HTTPS responses and expose only the intended API routes.

## 11. What this demonstration does not show yet

The current demonstration does not include:

- Order Service payment authorization and order confirmation.
- Order confirmation after payment.
- Message broker delivery.
- Shipment creation.
- Notifications.

Those scenarios will be added incrementally as the Order Saga integration is implemented.
