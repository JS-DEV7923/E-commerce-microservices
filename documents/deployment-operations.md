# Deployment and Operations Runbook

## 1. Scope

This runbook describes the current local and AWS deployment model. It is written for learning and operations practice. Commands that change data or deploy software are clearly marked.

## 2. Local development

### Prerequisites

- Java 21 for local parity with CI and Docker.
- Docker Desktop.
- Git.

The checked-in Maven wrappers use Maven 3.10.3. The host Java installation should be Java 21 even though the current development machine previously reported Java 26.

### Configuration

Create a local `.env` file with:

```dotenv
POSTGRES_USER=<local database user>
POSTGRES_PASSWORD=<local database password>
GRAFANA_ADMIN_PASSWORD=<local Grafana password>
```

Never commit `.env` or place real credentials in application properties.

### Start the local stack

```bash
docker compose --env-file .env up -d
```

This starts the databases, applications, Prometheus and Grafana.

### Verify local services

```bash
curl http://127.0.0.1:18081/actuator/health
curl http://127.0.0.1:18082/actuator/health
curl http://127.0.0.1:18083/actuator/health
curl http://127.0.0.1:18084/actuator/health
```

Expected result:

```json
{"groups":["liveness","readiness"],"status":"UP"}
```

### Stop the local stack

```bash
docker compose --env-file .env down
```

Do not add `-v` unless you intentionally want to delete local database volumes.

## 3. CI pipeline

The workflow is `.github/workflows/ci.yml`.

### Pull requests to `main`

The workflow runs independent verification jobs for Product, Inventory, Order and Payment. Each job:

1. Starts a PostgreSQL 16.16 service container.
2. Installs Java 21 Temurin.
3. Runs the service Maven wrapper with `clean verify`.

The current test classes are context-load tests. They verify application startup and database configuration but do not yet cover comprehensive business behavior.

### Pushes to `main`

After all four verification jobs pass, the workflow:

1. Builds multi-platform images for `linux/amd64` and `linux/arm64`.
2. Publishes images to GHCR.
3. Publishes `latest` and Git SHA tags.
4. Authenticates to AWS using GitHub OIDC.
5. Sends an AWS SSM command to the EC2 instance.
6. Pulls the `main` branch on EC2.
7. Runs `scripts/deploy-aws.sh`.
8. Polls the SSM command result.

### Deployment safety rule

Never push to `main` without explicit approval. A push to `main` triggers the AWS deployment path.

### Image-tag review point

The workflow publishes `latest` and commit-SHA tags to GHCR. During an automated deployment, GitHub Actions passes the triggering commit SHA as `PRODUCT_IMAGE_TAG`, `INVENTORY_IMAGE_TAG`, `ORDER_IMAGE_TAG` and `PAYMENT_IMAGE_TAG` to the EC2 deployment script. This makes all four deployed images immutable and ties them to the source commit. Compose keeps service-specific defaults for a manual deployment where no tag is supplied.

## 4. EC2 deployment

### Connection

```bash
ssh -i ~/Desktop/ecommerce-ec2-key.pem \
  -p 2222 ec2-user@13.205.68.33
```

Normal deployments use SSM rather than SSH.

### Application directory

```text
/home/ec2-user/E-commerce-microservices
```

### Deployment script behavior

`scripts/deploy-aws.sh`:

1. Requires the EC2 `.env` file.
2. Pulls images using `docker-compose.aws.yml`.
3. Runs `docker compose up -d --remove-orphans`.
4. Polls the dedicated management ports `127.0.0.1:18081`, `18082`, `18083` and `18084`.
5. Fails if any service does not report `UP` within the retry window.

### Current AWS Compose behavior

The repository AWS Compose file defines four PostgreSQL containers and four application containers, including Payment Service. All four application images can be selected with these optional `.env` settings:

```text
PRODUCT_IMAGE_TAG=<GHCR tag>
INVENTORY_IMAGE_TAG=<GHCR tag>
ORDER_IMAGE_TAG=<GHCR tag>
PAYMENT_IMAGE_TAG=<GHCR tag>
```

If the settings are absent, Product and Inventory default to `hardening-20261222`, while Order and Payment default to `latest`. The automated deployment sets all four to the same commit-SHA tag produced by CI. To roll back manually, set all four to a previously successful SHA before running `scripts/deploy-aws.sh`. Payment is internal-only and is bound to loopback like the other application services; Order reaches it over the Compose network at `http://payment-service:8084`.

The Order Service uses Flyway for versioned schema changes. Existing databases are baselined at version `0`, then `V1__allow_payment_saga_statuses.sql` is applied. The EC2 deployment was verified with successful `flyway_schema_history` records for both versions. `spring.jpa.hibernate.ddl-auto=update` remains temporarily enabled so fresh learning-environment databases can still bootstrap; future work can move complete schema ownership to Flyway and change this to `validate`.

Application APIs remain on ports `8081`–`8084`. Actuator health and Prometheus endpoints use management ports `18081`–`18084`. `MANAGEMENT_BIND_ADDRESS` defaults to `127.0.0.1`; after a monitoring host and security-group rule are ready, the EC2 `.env` can set it to the application host's private interface so only the monitoring security group can scrape those ports.

The live EC2 checkout also contains an untracked `docker-compose.aws.yml.pre-hardening-20261222` backup. It was not used by the running Compose project during the 22 December 2026 inspection.

## 5. Nginx and HTTPS

Nginx is the public edge gateway.

| Public route | Upstream |
|---|---|
| `/api/products` | `127.0.0.1:8081` |
| `/api/inventory` | `127.0.0.1:8082` |
| `/api/orders` | `127.0.0.1:8083` |

Current edge controls:

- HTTP to HTTPS redirect for the configured domain.
- TLS 1.2 and TLS 1.3.
- Let's Encrypt certificate.
- 10 requests/second per client IP.
- Burst of 20 requests with `nodelay`.
- HTTP 429 when the edge rate limit is exceeded.
- HSTS, content-type, frame and referrer security headers.
- Unknown routes return JSON 404.

Validate Nginx after configuration changes:

```bash
sudo nginx -t
sudo systemctl reload nginx
```

## 6. TLS renewal

Certbot renewal is managed by `certbot-renew.timer`. The deploy hook:

1. Runs `nginx -t`.
2. Reloads Nginx.

Inspect status:

```bash
systemctl list-timers --all | grep certbot
sudo certbot certificates
```

## 7. Observability

Local monitoring uses:

- Prometheus `v3.5.0` on port `9090`.
- Grafana `12.1.0` on port `3000`.
- Spring Actuator health and Prometheus endpoints.
- Micrometer HTTP request histograms.
- Resilience4j metrics from the Order Service.
- Local Prometheus alert rules for scrape-target availability and elevated HTTP 5xx rates.
- The existing eight-panel Grafana dashboard, provisioned from `monitoring/grafana/`.

Prometheus and Grafana are not deployed to the application EC2 instance. The separate monitoring-host configuration is available in `docker-compose.monitoring.aws.yml` and `documents/monitoring-aws.md`. The live application management endpoints remain loopback-only until `MANAGEMENT_BIND_ADDRESS` is changed after the monitoring security-group rule is ready. The repository contains Grafana datasource, dashboard and Prometheus alert-rule provisioning, but not Alertmanager notification configuration.

## 8. Routine health checks

### EC2 container status

```bash
docker ps
docker compose --env-file .env -f docker-compose.aws.yml ps
```

### Application health

```bash
for port in 18081 18082 18083 18084; do
  curl -fsS "http://127.0.0.1:${port}/actuator/health"
done
```

### Public gateway

```bash
curl -fsS https://api.dev7923.xyz/
curl -fsS https://api.dev7923.xyz/api/products
curl -fsS https://api.dev7923.xyz/api/inventory
```

### Logs

```bash
docker logs --tail 100 ecommerce-product-service
docker logs --tail 100 ecommerce-inventory-service
docker logs --tail 100 ecommerce-order-service
docker logs --tail 100 ecommerce-payment-service
sudo journalctl -u nginx --since "1 hour ago"
```

## 9. Troubleshooting guide

### Application does not become healthy

1. Check `docker compose ps`.
2. Inspect the affected container logs.
3. Check PostgreSQL container health.
4. Confirm the `.env` values exist on EC2 without printing them.
5. Confirm the loopback port is listening.

### Public API returns 502 or 503

1. Check Nginx syntax and error logs.
2. Check the relevant application container.
3. Query the application health endpoint through loopback.
4. Check the downstream dependency if the failure originates in Order Service.

### Deployment fails through SSM

1. Check the GitHub Actions SSM command output.
2. Confirm the SSM agent is active.
3. Confirm the EC2 instance can reach GHCR.
4. Confirm the requested image tag exists.
5. Run the deployment script only after reviewing the failure.

## 10. Current operational risks

- The EC2 host has approximately 2 GiB RAM, no swap and limited free memory.
- Application containers do not define Docker healthchecks; the deployment script checks HTTP health instead.
- Automated deployment uses the triggering commit SHA for all four application image tags; service-specific defaults remain only as manual fallbacks.
- JPA currently uses `ddl-auto=update` as a transitional fresh-database bootstrap; existing database changes are now managed by Flyway.
