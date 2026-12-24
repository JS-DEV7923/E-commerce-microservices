# E-commerce Microservices

This repository is a hands-on Spring Boot microservices learning project for an e-commerce order flow.

Current services:

- Product Service — catalogue CRUD and pricing on port 8081.
- Inventory Service — stock reservation and release on port 8082.
- Order Service — synchronous Saga orchestration, idempotency and recovery on port 8083.
- Payment Service — payment lifecycle and idempotent operations on port 8084 (local learning slice).

The local stack uses Docker Compose, four PostgreSQL databases, four application services, Prometheus and Grafana. AWS EC2 currently runs the existing application and database containers behind Nginx; Payment Service deployment is not wired into the AWS pipeline yet. Prometheus and Grafana remain local because the EC2 host has approximately 2 GiB RAM.

## Start locally

Create a local `.env` file with `POSTGRES_USER`, `POSTGRES_PASSWORD` and `GRAFANA_ADMIN_PASSWORD`, then run:

```bash
docker compose --env-file .env up -d
```

See the [deployment and operations runbook](documents/deployment-operations.md) for verification and troubleshooting commands.

## Documentation

The [current project context](documents/current-project-context.md) records the verified codebase, CI/CD pipeline and EC2 state. The [documentation index](documents/README.md) links to the architecture, Saga, data model, OpenAPI contract, runbook, demo and ADRs.

## Important workflow rule

The GitHub Actions workflow deploys on every push to `main` after tests and image publication succeed. Use a feature branch while learning and merge to `main` only when you intend to exercise the deployment path.
