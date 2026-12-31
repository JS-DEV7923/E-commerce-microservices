# Milestone Status and Evidence

## 1. Current checkpoint

**As of:** 25 December 2026
**Current repository commit:** `b277b5d` — Flyway schema management is committed, published and deployed to EC2.
**Current checkpoint:** Flyway deployment verified; Observability and monitoring is the next hands-on slice

## 2. Completed capabilities

| Area | Status | Evidence |
|---|---|---|
| Product Service | Complete | CRUD API, JPA persistence and live HTTP verification |
| Inventory Service | Complete | Stock API, pessimistic locking and reservation/release protection |
| Order Service | Complete for current scope | REST orchestration, order persistence and recovery scheduler |
| Payment Service | Complete for current local learning slice | Local lifecycle API, PostgreSQL persistence, idempotent operations, simulated-provider success/decline behavior and Order Saga integration verified with `curl` |
| Database isolation | Complete | Separate PostgreSQL database per service |
| Saga/idempotency | Complete for current synchronous payment flow | Durable idempotency records, request hashes, reservation UUIDs, payment authorization, compensation and stale-workflow recovery |
| Resilience | Complete for current downstream calls | Retry, circuit breaker, bulkhead and rate limiter in Order Service |
| Containerization | Complete | Dockerfiles and Compose configurations |
| CI verification | Complete | Four independent Maven verification jobs |
| Image publishing | Complete | GHCR multi-platform images |
| AWS deployment | Complete | GitHub OIDC, SSM and deployment script |
| Database migrations | Complete for current scope | Order Service Flyway baseline and `V1` migration verified locally and on EC2 |
| Observability | Complete for current local scope | All four local targets are healthy; two alert rules are loaded; the eight-panel Grafana dashboard is provisioned and verified locally; AWS monitoring-host configuration is prepared but not deployed |
| Security hardening | Verified for the current local learning slice | Container hardening, Inventory/Payment JWT checks, Order unauthenticated rejection, viewer GET 200/POST 403, operator POST 201 and same-key replay; AWS identity-provider rollout and customer ownership isolation remain pending |
| Centralized logging/alerting | Planned | No structured logging, correlation IDs, centralized log collector or Alertmanager notification path are present in the repository |
| HTTPS gateway | Complete | Nginx, Let's Encrypt, rate limiting and security headers |

## 3. Milestone 22 status

The instrumentation foundation is present in all four services. The repository now contains two local Prometheus alert rules—service-target availability and sustained HTTP 5xx rate—and the existing eight-panel Grafana dashboard is provisioned from the repository. Alertmanager notification delivery is not yet present, and the AWS Compose file intentionally does not start Prometheus or Grafana. The live EC2 inspection confirmed that all four application metric endpoints respond on loopback but no collector is running there.

The local hands-on verification is complete: all four Prometheus targets are healthy, both alert rules are loaded and inactive, and the eight-panel dashboard is provisioned. Prometheus and Grafana remain intentionally local-only because of the resource-constrained EC2 host. Flyway is now deployed for the Order Service; future schema changes must be added as new versioned migrations.

## 4. Milestone 39 documentation delivered

This documentation package provides the current versions of:

- System architecture documentation.
- Runtime and deployment topology.
- Order Saga and recovery sequence diagrams.
- Data model and ER diagrams.
- OpenAPI REST contract.
- Deployment and troubleshooting runbook.
- Architecture Decision Records.
- Current demonstration runbook.

## 5. Milestone 40 status

Milestone 40 is not complete yet.

The current system can demonstrate:

1. Product creation and retrieval.
2. Inventory creation and retrieval.
3. Stock reservation and release.
4. Order creation with an idempotency key.
5. Replaying the same order safely.
6. Inventory compensation and Saga recovery behavior.
7. Resilience4j failure handling.
8. HTTPS access through Nginx.
9. Payment authorization before order confirmation.
10. Provider-decline compensation and payment-outage recovery.

The direct Payment Service lifecycle and synchronous payment-backed Order Saga are locally demonstrable. The full target demonstration is still missing:

- Capture and refund orchestration from Order Service.
- Shipment initiation.
- Customer notifications.
- Asynchronous event flow.

## 6. Next milestones

The recommended learning order remains:

1. Finish Milestone 22 — Observability and monitoring verification.
2. Milestone 23 — Production security hardening.
3. Milestone 24 — Centralized logging and alerting.
4. Complete the Payment Service local slice with an explicit capture/refund decision.
5. Milestone 26 — Message broker and asynchronous communication.
6. Milestone 27 — Complete Order Saga and transactional outbox.
7. Milestone 28 — Shipping and Notification Services.

The Payment Service must preserve the existing idempotency and compensation semantics.
