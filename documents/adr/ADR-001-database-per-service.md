# ADR-001: Database per Service

## Status

Accepted and implemented.

## Context

Product, inventory and order data have different ownership and consistency requirements. A shared database would make service boundaries mostly nominal and would allow one service to bypass another service's business rules.

## Decision

Each service owns a separate PostgreSQL database:

- Product Service → `product_db`
- Inventory Service → `inventory_db`
- Order Service → `order_db`

Cross-service references are scalar IDs and are resolved through REST APIs.

## Consequences

Positive:

- Clear ownership boundaries.
- Independent schema evolution.
- A service cannot directly mutate another service's data.
- The design teaches distributed consistency instead of hiding it in one database transaction.

Trade-offs:

- Cross-service workflows need Saga or messaging patterns.
- Reporting across domains requires explicit read models or API composition.
- Data consistency is not automatically transactional across services.
