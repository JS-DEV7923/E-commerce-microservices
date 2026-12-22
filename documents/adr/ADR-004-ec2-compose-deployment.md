# ADR-004: Docker Compose Deployment on EC2

## Status

Accepted and implemented for the current learning environment.

## Context

The project needs a realistic cloud deployment while keeping infrastructure understandable and inexpensive. The current application is small enough to run on one ARM64 EC2 instance.

## Decision

Run the three services and their PostgreSQL databases with Docker Compose on an Amazon Linux 2023 EC2 `t4g.small` instance. Use GitHub Actions, GHCR, GitHub OIDC and AWS SSM for deployment automation.

## Consequences

Positive:

- Clear container and deployment fundamentals.
- No inbound deployment port is required; SSM performs the remote command.
- ARM64 image builds match the instance architecture.
- Deployment can be verified with health checks.

Trade-offs:

- One host is a single failure domain.
- Resource limits constrain additional infrastructure.
- Scaling and service isolation are manual.
- Future ECS/RDS migration will require operational redesign.
