# Data Model and Database Ownership

## 1. Database-per-service rule

Each microservice owns its own PostgreSQL database. Services communicate through APIs, not through cross-service database queries or JPA relationships.

```mermaid
flowchart LR
    P[Product Service] --> PDB[(product_db)]
    I[Inventory Service] --> IDB[(inventory_db)]
    O[Order Service] --> ODB[(order_db)]
```

## 2. Entity relationship diagram

The dashed relationships are logical references across service boundaries. They are not database foreign keys.

```mermaid
erDiagram
    PRODUCTS {
        BIGINT id PK
        VARCHAR name "not null"
        DECIMAL price "precision 12, scale 2"
    }

    INVENTORY {
        BIGINT id PK
        BIGINT product_id UK "logical Product ID"
        INTEGER available_quantity
    }

    RESERVATIONS {
        BIGINT id PK
        UUID reservation_id UK
        BIGINT product_id "logical Product ID"
        INTEGER quantity
        VARCHAR status "RESERVED or RELEASED"
    }

    ORDERS {
        BIGINT id PK
        BIGINT product_id "logical Product ID"
        VARCHAR product_name "snapshot"
        DECIMAL unit_price "snapshot"
        INTEGER quantity
        DECIMAL total_price
        VARCHAR status "PENDING, CONFIRMED or CANCELLED"
        VARCHAR idempotency_key UK
    }

    IDEMPOTENCY_RECORDS {
        BIGINT id PK
        VARCHAR idempotency_key UK
        VARCHAR request_hash
        UUID reservation_id UK
        VARCHAR status
        BIGINT order_id "logical Order ID"
        BIGINT product_id "logical Product ID"
        INTEGER quantity
        VARCHAR product_name "snapshot"
        DECIMAL unit_price "snapshot"
        TIMESTAMP created_at
        TIMESTAMP updated_at
        BIGINT version "optimistic lock"
    }

    PRODUCTS }o..|| INVENTORY : "logical productId"
    PRODUCTS }o..|| RESERVATIONS : "logical productId"
    PRODUCTS }o..|| ORDERS : "logical productId"
    ORDERS ||..|| IDEMPOTENCY_RECORDS : "logical orderId"
```

## 3. Product database

### `products`

| Column | Type | Constraints |
|---|---|---|
| `id` | `BIGINT` | Primary key, generated |
| `name` | `VARCHAR` | Not null |
| `price` | `DECIMAL(12,2)` | Not null, positive at API validation |

## 4. Inventory database

### `inventory`

| Column | Type | Constraints |
|---|---|---|
| `id` | `BIGINT` | Primary key, generated |
| `product_id` | `BIGINT` | Not null, unique |
| `available_quantity` | `INTEGER` | Not null |

### `reservations`

| Column | Type | Constraints |
|---|---|---|
| `id` | `BIGINT` | Primary key, generated |
| `reservation_id` | `UUID` | Not null, unique |
| `product_id` | `BIGINT` | Not null |
| `quantity` | `INTEGER` | Not null |
| `status` | `VARCHAR` | Not null; `RESERVED` or `RELEASED` |

Inventory reservation changes use a pessimistic write lock on the inventory row.

## 5. Order database

### `orders`

| Column | Type | Constraints |
|---|---|---|
| `id` | `BIGINT` | Primary key, generated |
| `product_id` | `BIGINT` | Not null |
| `product_name` | `VARCHAR` | Not null, snapshot |
| `unit_price` | `DECIMAL(12,2)` | Not null, snapshot |
| `quantity` | `INTEGER` | Not null |
| `total_price` | `DECIMAL(12,2)` | Not null |
| `status` | `VARCHAR` | Not null |
| `idempotency_key` | `VARCHAR` | Not null, unique |

### `idempotency_records`

| Column | Type | Constraints |
|---|---|---|
| `id` | `BIGINT` | Primary key, generated |
| `idempotency_key` | `VARCHAR` | Not null, unique |
| `request_hash` | `VARCHAR` | Not null |
| `reservation_id` | `UUID` | Not null, unique |
| `status` | `VARCHAR` | Not null |
| `order_id` | `BIGINT` | Logical reference to `orders.id` |
| `payment_id` | `UUID` | Logical reference to `payments.id` |
| `product_id` | `BIGINT` | Not null |
| `quantity` | `INTEGER` | Not null |
| `product_name` | `VARCHAR` | Snapshot |
| `unit_price` | `DECIMAL` | Snapshot |
| `created_at` | `TIMESTAMP` | Not null |
| `updated_at` | `TIMESTAMP` | Not null |
| `version` | `BIGINT` | JPA optimistic-lock column |

## 6. Schema management

The current services use:

```properties
spring.jpa.hibernate.ddl-auto=update
```

This is suitable for the current learning environment but should be replaced or complemented by an explicit migration strategy such as Flyway or Liquibase before production-scale evolution.

### Payment Saga status constraint

The `idempotency_records` table has a PostgreSQL `CHECK` constraint that
whitelists the values of `status`. Adding Java enum values does not update an
existing PostgreSQL check constraint when `ddl-auto=update` is enabled.

When upgrading an existing order database to the payment-aware Saga, Flyway
automatically applies the versioned migration at:

```text
order-service/src/main/resources/db/migration/V1__allow_payment_saga_statuses.sql
```

Existing databases are baselined at Flyway version `0`, then the migration
adds `PAYMENT_PENDING` and `PAYMENT_AUTHORIZED` while preserving all existing
status values. Fresh learning-environment databases continue to be bootstrapped
by Hibernate, and the migration safely does nothing until the table exists.
