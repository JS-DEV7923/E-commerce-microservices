# Current Project Context

## Verification record

This page is a snapshot of the project as verified on **25 December 2026**.

| Source | Verified state |
|---|---|
| Local branch | `main` |
| Local commit | `main` / `b277b5d` — Flyway schema management |
| EC2 branch/commit | `main` / `b277b5d` deployed successfully through GitHub Actions |
| EC2 host | Amazon Linux 2023, ARM64, approximately 1.8 GiB RAM, no swap |
| EC2 repository | `/home/ec2-user/E-commerce-microservices` |
| EC2 public edge | Nginx on ports `80` and `443` |
| Application API ports | `127.0.0.1:8081`, `127.0.0.1:8082`, `127.0.0.1:8083`, `127.0.0.1:8084` |
| Management ports | `18081`–`18084` for health and Prometheus; loopback by default |

The inspection used read-only repository, Docker, systemd and HTTP commands. No secret values were read or recorded.

## What the codebase is

This is a Spring Boot microservices platform for a small e-commerce order flow:

| Service | Responsibility | Port | Database |
|---|---|---:|---|
| Product Service | Product catalogue CRUD and pricing | 8081 | `product_db` |
| Inventory Service | Stock management, reservation and release | 8082 | `inventory_db` |
| Order Service | Order creation, idempotency, Saga orchestration and recovery | 8083 | `order_db` |
| Payment Service | Payment lifecycle and idempotent payment operations | 8084 | `payment_db` |

The services use Java 21, Spring Boot 4.2.0, Spring MVC, Spring Data JPA and PostgreSQL 16.16. The Order Service calls Product and Inventory synchronously using REST and applies Resilience4j policies to those calls.

The current order workflow uses a synchronous payment-backed Saga: Product lookup, inventory reservation, pending order creation, payment creation, payment authorization and order confirmation. Provider decline compensates inventory, and payment outages remain recoverable through durable `PAYMENT_PENDING` state. Shipment, notification, broker, transactional outbox, authentication and distributed tracing are still future work.

## Repository map

- `product-service/`, `inventory-service/`, `order-service/`, `payment-service/`: service source and runtime configuration. Payment Service is now buildable and runnable through the root local Compose stack.
- `docker-compose.yml`: local application, database, Prometheus and Grafana stack.
- `docker-compose.aws.yml`: application and database stack on the application EC2 host.
- `docker-compose.monitoring.aws.yml`: separate monitoring-host Prometheus and Grafana stack; not deployed yet.
- `monitoring/`: local Prometheus Compose file and scrape configuration.
- `.github/workflows/ci.yml`: test, image publication and EC2 deployment pipeline.
- `scripts/deploy-aws.sh`: EC2 pull, restart and health-gate script.
- `backups/`: checked-in PostgreSQL dump files; treat these as data artifacts and verify their handling before sharing the repository.
- `documents/`: current-state documentation package, including Flyway migration notes and the operational runbook.

Each service currently has one Spring context-load test. The test suite is a useful CI smoke check, but it is not yet comprehensive business, integration, contract or end-to-end coverage.

## CI/CD pipeline

The single workflow is `.github/workflows/ci.yml`.

### Pull requests and pushes to `main`

Four independent jobs start PostgreSQL 16.16, install Temurin Java 21 and run `./mvnw -B clean verify` in the corresponding service directory.

### Pushes to `main`

After all service tests pass, the workflow:

1. Builds `linux/amd64` and `linux/arm64` images with Docker Buildx and QEMU.
2. Pushes each image to GHCR with `latest` and `${{ github.sha }}` tags.
3. Assumes the AWS role through GitHub OIDC.
4. Sends an AWS SSM command to the EC2 instance.
5. Runs `git pull --ff-only origin main` and `bash scripts/deploy-aws.sh` on the host.
6. Polls the SSM command result and fails the workflow when deployment does not succeed.

The deployment script pulls the image names from `docker-compose.aws.yml`, recreates the stack and checks all four dedicated management health endpoints for an `UP` response. AWS Compose now includes Payment Service and passes `PAYMENT_SERVICE_URL=http://payment-service:8084` to Order Service. The optional `MANAGEMENT_BIND_ADDRESS` setting controls whether management ports remain loopback-only or become reachable through the private network after a monitoring security group is configured.

### CI/CD deployment tag strategy

The deployment path now passes the triggering commit SHA as `PRODUCT_IMAGE_TAG`, `INVENTORY_IMAGE_TAG`, `ORDER_IMAGE_TAG` and `PAYMENT_IMAGE_TAG`, so automated deployment uses immutable images produced by that CI run. Compose keeps service-specific defaults when deployment is run manually without explicit tags. Rollback is performed by rerunning the deployment with all four variables set to a previously successful SHA.

## Live EC2 state

After the Flyway deployment, the host reported:

- all three PostgreSQL containers healthy;
- four application containers running: Product and Inventory on the `hardening-20261222` images, Order and Payment on the deployed commit-SHA images;
- application health endpoints returning HTTP 200;
- Order Service Flyway baseline `0` and migration `1` recorded successfully in `flyway_schema_history`;
- the `idempotency_records` constraint accepting the payment Saga states;
- all four `/actuator/prometheus` endpoints returning HTTP 200;
- Nginx active on ports 80 and 443;
- the Certbot renewal timer active;
- no Prometheus or Grafana containers and no listeners on ports 9090 or 3000;
- application containers running as `spring:spring`, with a read-only root filesystem and all Linux capabilities dropped;
- approximately 400 MiB available memory and 3.7 GiB free disk space at the time of inspection.

The EC2 checkout also contains an untracked file named `docker-compose.aws.yml.pre-hardening-20261222`. It was not used by the running Compose project during inspection. It should be reviewed and either retained intentionally outside the repository or removed through an explicit housekeeping decision; it was not changed during this work.

## Observability status

The project has the instrumentation foundation:

- Spring Actuator health endpoints.
- Micrometer Prometheus registry in all four local services.
- Prometheus endpoints exposed at `/actuator/prometheus`.
- HTTP request histogram configuration.
- Resilience4j configuration in Order Service for circuit breakers, retries, bulkhead and rate limiter.
- A local Prometheus scrape configuration for all four services.
- Local Prometheus alert rules for service availability and sustained HTTP 5xx rates.
- The existing eight-panel Grafana dashboard exported to `monitoring/grafana/dashboards/ecommerce-overview.json` and provisioned on local startup.

The local monitoring slice is verified; the following boundaries remain:

- Prometheus and Grafana run in the local Compose stack, not in the EC2 stack.
- Grafana dashboard and datasource provisioning are present for the local stack.
- No Alertmanager notification configuration is present in the repository.
- No centralized structured logging, correlation ID, or distributed tracing implementation is present.
- The application EC2 host exposes management endpoints on loopback by default; the separate monitoring host is not deployed yet.

This is the correct interpretation of Milestone 22: local instrumentation, alert rules and dashboard provisioning are complete for the current learning scope. Alertmanager notifications and EC2-side monitoring are intentionally deferred.

## Security status

Already present in the current deployment:

- non-root application containers;
- dropped container capabilities;
- read-only application container filesystems with a `/tmp` tmpfs;
- loopback-only application bindings;
- Nginx TLS, rate limiting and security headers;
- SSH on port 2222 using the supplied key-based access path.

Implemented locally and verified for the current slice:

- JWT authentication and scope authorization for Inventory and Payment;
- Inventory audience validation for the `inventory-service` audience, verified through the successful Saga for order 62;
- Payment audience validation for the `payment-service` audience;
- Order inbound JWT role policy verified locally: viewer GET 200/POST 403,
  operator POST 201, and same-key replay returned the same order/payment IDs;

Not implemented or not verified as complete:

- complete user-facing authentication and role-based authorization across all APIs;
- secrets manager integration;
- dependency and image vulnerability scanning;
- a reviewed least-privilege IAM policy set.

Container hardening is therefore a completed current-scope improvement, not a replacement for Milestone 23 application security.

## Recommended slow learning sequence

1. Implement Milestone 23 in small slices: first authentication, then password/token handling, then authorization tests, then secret storage and scans.
3. Implement Milestone 24 with a correlation ID in the gateway and services before introducing a larger logging platform.
4. Resolve the image-tag deployment gap and add a deployment/rollback exercise.
5. Continue the local Payment Service slice by deciding how capture and refund should fit into the Order lifecycle, then move to asynchronous messaging and the transactional outbox.

The target architecture in the milestone notes is a roadmap, not a description of the current deployment.
