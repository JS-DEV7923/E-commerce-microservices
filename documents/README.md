# E-Commerce Order Management System

## Current-State Documentation Package

**Documentation date:** 22 December 2026  
**Repository branch:** `main`  
**Verified commit:** `7236e72` — `Harden application containers and runtime configuration`

This directory documents the system that currently exists. It is intentionally separate from the application source and from the older API notes under `docs/diagrams/`.

## Documents

| Document | Purpose |
|---|---|
| [Current Project Context](current-project-context.md) | Verified local codebase, CI/CD pipeline, EC2 state, gaps and learning sequence |
| [Architecture](architecture.md) | System components, boundaries, runtime topology and configuration |
| [Order Saga and Recovery](order-saga.md) | Order workflow, idempotency, compensation and recovery behavior |
| [Data Model](data-model.md) | Service-owned database entities and relationships |
| [OpenAPI Contract](openapi.yaml) | Machine-readable REST contract for the current APIs |
| [Deployment and Operations](deployment-operations.md) | Local setup, CI/CD, EC2, Docker, Nginx, TLS and operational checks |
| [AWS Monitoring Host](monitoring-aws.md) | Separate EC2 Prometheus/Grafana stack, private scraping and public HTTPS design |
| [Milestone Status](milestone-status.md) | What is complete, verified, next, and intentionally not implemented |
| [Current Demonstration Runbook](demo-runbook.md) | Hands-on demonstration of the functionality currently available |
| [Payment Service](payment-service.md) | Local payment lifecycle, idempotency rules and `curl` examples |
| [Application Security](security.md) | First JWT resource-server slice, Keycloak/Cognito issuer configuration and manual verification |
| [Interview Learning — Security](Exp/interview-learning-security.md) | STAR-format debugging explanation of the Order `302`, downstream `403` and final service-auth resolution |
| [Architecture Decision Records](adr/README.md) | Decisions and the reasoning behind the current architecture |

## Current scope

Implemented and deployed:

- Product Service
- Inventory Service
- Order Service
- PostgreSQL database per service
- Synchronous REST communication
- Order Saga orchestration with payment authorization
- Idempotency and inventory reservation protection
- Payment Service lifecycle and idempotent payment operations (local learning slice)
- Saga recovery scheduler
- Resilience4j retry, circuit breaker, bulkhead and rate limiter behavior
- Docker Compose deployment on AWS EC2
- GitHub Actions CI/CD with GHCR, GitHub OIDC and AWS SSM
- Prometheus/Grafana instrumentation available locally; AWS monitoring-host configuration prepared but not deployed
- Nginx HTTPS gateway with rate limiting and security headers
- Container hardening and SSH hardening

Not yet implemented:

- Payment capture/refund orchestration from Order Service
- Message broker or asynchronous events
- Transactional outbox
- Authentication and authorization
- Shipping and notification services
- Distributed tracing
- ECS, RDS or Terraform migration

Those items are future roadmap work and are not presented as current capabilities.

## Evidence basis

This package was prepared from:

- The checked-out source code and configuration.
- The GitHub Actions workflow in `.github/workflows/ci.yml`.
- The AWS Compose and deployment scripts.
- The live EC2 host at `13.205.68.33` over SSH port `2222`.
- Read-only verification of Docker, Nginx, systemd, health endpoints and local metric endpoints.

No credentials or secret values are included in this documentation.
