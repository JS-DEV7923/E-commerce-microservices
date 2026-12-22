# Current Demonstration Runbook

## 1. Purpose

This runbook demonstrates the functionality that currently exists. It intentionally stops before payment, shipping and notifications because those capabilities have not been implemented.

Use a disposable product, inventory record and unique idempotency keys when running write operations.

## 2. Environment choices

### Local

```text
Product Service:   http://localhost:8081
Inventory Service: http://localhost:8082
Order Service:     http://localhost:8083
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
```

All three services should return status `UP`.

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
- The order status is currently `PENDING`.
- Inventory decreases from 10 to 8.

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

## 7. Demonstrate direct compensation

Use the reservation ID from a controlled inventory test and call:

```bash
curl -i -X POST http://localhost:8082/api/inventory/PRODUCT_ID/release \
  -H 'Content-Type: application/json' \
  -d '{"reservationId":"RESERVATION_UUID","quantity":2}'
```

The original reservation ID and quantity must be used. Repeating the release must not add stock twice.

## 8. Demonstrate operational resilience

The repository contains test scripts and the Order Service has configured handling for:

- Downstream timeouts.
- Circuit-breaker rejection.
- Bulkhead rejection.
- Rate-limiter rejection.
- Stale Saga recovery.

Run failure demonstrations only in a disposable environment and use unique idempotency keys. Do not run load or write tests against the public production gateway without explicit approval.

## 9. Public HTTPS demonstration

```bash
curl -i https://api.dev7923.xyz/
curl -i https://api.dev7923.xyz/api/products
curl -i https://api.dev7923.xyz/api/inventory
```

The gateway should return HTTPS responses and expose only the intended API routes.

## 10. What this demonstration does not show yet

The current demonstration does not include:

- Payment initiation or authorization.
- Payment failure or refund.
- Order confirmation after payment.
- Message broker delivery.
- Shipment creation.
- Notifications.

Those scenarios will be added incrementally after the Payment Service is designed and implemented.
