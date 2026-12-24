# System Architecture

## 1. Purpose

The E-Commerce Order Management System is a backend microservices application for managing products, inventory and orders. Each service has an independent business responsibility and database. The Order Service coordinates the current distributed workflow.

## 2. Logical architecture

```mermaid
flowchart LR
    Client[Client / Postman / Consumer]
    Edge[Nginx HTTPS Gateway]
    Product[Product Service\n:8081]
    Inventory[Inventory Service\n:8082]
    Order[Order Service\n:8083]
    Payment[Payment Service\n:8084 local]
    ProductDB[(product_db)]
    InventoryDB[(inventory_db)]
    OrderDB[(order_db)]
    PaymentDB[(payment_db)]
    Prometheus[Prometheus\nlocal only]
    Grafana[Grafana\nlocal only]

    Client --> Edge
    Edge --> Product
    Edge --> Inventory
    Edge --> Order

    Product --> ProductDB
    Inventory --> InventoryDB
    Order --> OrderDB
    Payment --> PaymentDB
    Order -->|synchronous REST| Product
    Order -->|synchronous REST| Inventory
    Order -->|synchronous REST| Payment

    Prometheus -->|scrapes /actuator/prometheus| Product
    Prometheus -->|scrapes /actuator/prometheus| Inventory
    Prometheus -->|scrapes /actuator/prometheus| Order
    Grafana --> Prometheus
```

## 3. Service responsibilities

### Product Service

- Owns product catalogue data.
- Creates, retrieves, updates and deletes products.
- Exposes product name and price to the Order Service.
- Runs on port `8081`.
- Owns the `products` table in `product_db`.

### Inventory Service

- Owns available stock.
- Creates and reads inventory records.
- Reserves and releases stock.
- Uses pessimistic row locking for concurrent stock changes.
- Uses reservation IDs to make retries safe.
- Runs on port `8082`.
- Owns the `inventory` and `reservations` tables in `inventory_db`.

### Order Service

- Owns order records and idempotency records.
- Calls Product Service and Inventory Service synchronously.
- Coordinates the current Saga.
- Applies Resilience4j policies to downstream calls.
- Recovers stale workflows every 15 seconds.
- Runs on port `8083`.
- Owns the `orders` and `idempotency_records` tables in `order_db`.

### Payment Service

- Owns payment lifecycle state and idempotent payment operations.
- Uses a configurable simulated provider for local success and decline scenarios.
- Is called by Order Service during payment creation and authorization.
- Runs locally on port `8084` for the current learning slice.
- Owns the `payments` and `payment_operations` tables in `payment_db`.

## 4. Runtime topology

### Local Docker Compose

The root `docker-compose.yml` runs:

- Three PostgreSQL 16.16 containers.
- Three application containers.
- Payment Service is currently run locally with Maven and is not yet included in the root Compose application services.
- Prometheus `v3.5.0`.
- Grafana `12.1.0`.

Application and database ports are bound to `127.0.0.1`. Monitoring is intended to remain local because the EC2 instance has limited memory.

### AWS EC2

The live environment is:

| Item | Value |
|---|---|
| OS | Amazon Linux 2023 |
| Architecture | ARM64 |
| Instance class | `t4g.small` |
| Memory | Approximately 2 GiB |
| Repository | `/home/ec2-user/E-commerce-microservices` |
| Public domain | `api.dev7923.xyz` |
| SSH | Port `2222`, public-key authentication |
| Application exposure | Loopback-only Docker port bindings |
| Public entry point | Nginx on ports `80` and `443` |

The AWS Compose file intentionally excludes Prometheus and Grafana.

The verified EC2 deployment at commit `7236e72` runs only the three application containers and three PostgreSQL containers. The application health and Prometheus endpoints respond on loopback, but no Prometheus or Grafana process is running on that host.

## 5. Technology baseline

| Area | Current technology |
|---|---|
| Language | Java 21 target |
| Framework | Spring Boot 4.2.0 |
| Build | Maven Wrapper 3.10.3 |
| Web | Spring MVC and `RestClient` |
| Persistence | Spring Data JPA / Hibernate |
| Database | PostgreSQL 16.16 |
| Resilience | Resilience4j 2.4.0 in Order Service |
| Containers | Docker, Docker Compose |
| Registry | GitHub Container Registry |
| CI/CD | GitHub Actions, GitHub OIDC and AWS SSM |
| Edge gateway | Nginx |
| TLS | Let's Encrypt / Certbot |
| Metrics | Spring Actuator, Micrometer, Prometheus and Grafana |

## 6. Configuration model

Database configuration is injected through environment variables:

```text
DB_URL
DB_USERNAME
DB_PASSWORD
```

Order Service downstream URLs are injected through:

```text
PRODUCT_SERVICE_URL
INVENTORY_SERVICE_URL
```

The application property files deliberately do not contain database passwords. The AWS `.env` file remains on the EC2 host and is not committed.

## 7. Current architectural boundaries

- Services must not access another service's database.
- Product IDs in Inventory are scalar references, not cross-database JPA relationships.
- The current workflow uses synchronous REST; there is no broker or event bus yet.
- Prometheus and Grafana are local-only at this stage.
- Public business traffic passes through Nginx; application ports are not publicly bound.

The deployment pipeline currently publishes `latest` and commit-SHA image tags, while the AWS Compose file pins `hardening-20261222`. This is a deployment gap to resolve before the next feature release.

## 8. Known future evolution

The next major architectural change is the Payment Service. It must extend the existing Order Saga and idempotency model instead of introducing a separate, incompatible workflow. A later milestone may introduce asynchronous messaging and a transactional outbox after the payment workflow is understood and tested.
