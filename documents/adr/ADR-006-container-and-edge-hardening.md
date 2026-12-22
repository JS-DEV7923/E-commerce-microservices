# ADR-006: Layered Container and Edge Hardening

## Status

Accepted and implemented for the current deployment.

## Context

The application is publicly reachable and runs on a small single-host instance. Security should be layered across the application, container, host and public gateway.

## Decision

The current deployment uses:

- Non-root application users inside containers.
- Dropped Linux capabilities.
- Read-only application container filesystems.
- Restricted `/tmp` tmpfs mounts.
- Loopback-only application and database port bindings.
- Nginx as the public HTTPS gateway.
- Nginx rate limiting and security headers.
- Let's Encrypt certificates with automated renewal.
- SSH on port 2222 with password and root login disabled.
- AWS SSM for normal deployments.

## Consequences

Positive:

- Reduces direct exposure of application and database ports.
- Limits container privileges.
- Adds edge-level request controls.
- Makes TLS renewal operational rather than manual.

Trade-offs:

- Configuration is spread across Docker, Nginx, systemd and AWS.
- Hardening must be revalidated when adding services.
- A future Payment Service needs the same runtime and edge controls.
