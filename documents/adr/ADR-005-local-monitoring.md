# ADR-005: Keep Prometheus and Grafana Local

## Status

Accepted and implemented for the current environment.

## Context

The EC2 instance has approximately 2 GiB RAM and currently runs six containers: three applications and three PostgreSQL databases. Prometheus and Grafana add operational value but are not required for the public application path.

## Decision

Run Prometheus and Grafana in the local Docker Compose stack. Do not deploy them to the current EC2 instance.

## Consequences

Positive:

- Preserves EC2 memory for the business services and databases.
- Keeps dashboards available for local development and resilience testing.
- Avoids adding an unnecessary public monitoring surface.

Trade-offs:

- Production metrics are not retained in the current AWS deployment.
- A future production platform needs a managed or separately sized monitoring solution.
