# Architecture Decision Records

These records describe decisions that are already reflected in the current system. They are not proposals for future work.

| ADR | Decision |
|---|---|
| [ADR-001](ADR-001-database-per-service.md) | Each microservice owns its database |
| [ADR-002](ADR-002-synchronous-rest.md) | Current inter-service communication uses synchronous REST |
| [ADR-003](ADR-003-idempotent-saga.md) | Order creation uses durable idempotency and compensating actions |
| [ADR-004](ADR-004-ec2-compose-deployment.md) | Current deployment uses Docker Compose on one EC2 instance |
| [ADR-005](ADR-005-local-monitoring.md) | Prometheus and Grafana remain local for the current resource budget |
| [ADR-006](ADR-006-container-and-edge-hardening.md) | Runtime and public edge are hardened with layered controls |
