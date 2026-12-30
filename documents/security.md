# Application Security — First Slice

## Current slice

Product Service now supports JWT bearer-token validation as a Spring Security
OAuth2 resource server.

Security is disabled by default until an identity provider is configured. This
keeps the existing local and AWS deployments stable while the first Keycloak
realm and Cognito user pool are prepared.

When enabled:

- `GET /api/products` and `GET /api/products/{id}` remain public;
- product creation, update and deletion require the `ADMIN` or `OPERATOR` role;
- missing or invalid tokens return `401 Unauthorized`;
- valid tokens without the required role return `403 Forbidden`;
- Actuator health and Prometheus endpoints remain readable for monitoring.

## Configuration

```dotenv
APP_SECURITY_ENABLED=true
APP_SECURITY_JWT_ISSUER_URI=<issuer-uri>
```

For a local Keycloak realm named `ecommerce`, the issuer is normally:

```text
http://localhost:8180/realms/ecommerce
```

When Product Service runs inside Docker Desktop and Keycloak runs on the host,
use the host-reachable address instead:

```text
http://host.docker.internal:8180/realms/ecommerce
```

For Amazon Cognito, the issuer has this form:

```text
https://cognito-idp.<region>.amazonaws.com/<user-pool-id>
```

The JWT converter accepts Keycloak realm roles from `realm_access.roles` and
Cognito groups from `cognito:groups`. Both are converted to Spring Security
role authorities.

## Manual verification

With security enabled, a public read remains possible:

```bash
curl -i http://localhost:8081/api/products
```

A write without a token must fail:

```bash
curl -i -X POST http://localhost:8081/api/products \
  -H 'Content-Type: application/json' \
  -d '{"name":"Secured Laptop","price":999.99}'
```

The next hands-on step is to create a local Keycloak realm, client, user and
role, obtain a token, and repeat the write with:

```text
Authorization: Bearer <access-token>
```

AWS Cognito configuration will be added after the local Keycloak flow is
understood and verified.

## Service-to-service authentication slice

Order Service uses the OAuth2 client-credentials grant for Inventory and Payment
calls. When enabled, each REST client obtains a token through its own Spring
client registration. Both registrations use the same Order machine identity.

| Registration ID (default) | Requested scopes | REST client |
|---|---|---|
| `inventory-client` | `inventory.write` | Inventory reservation and release |
| `payment-client` | `payment.read payment.write` | Payment creation, authorization and lookup |

Separate registration IDs keep the cached tokens distinct for the same
`order-service` principal. Each named interceptor is wired using `@Qualifier`.
Duplicate registration IDs and blank scope settings fail during startup.

Payment endpoint authorization is a subsequent implementation step. Sending a
token to Payment alone does not enforce permissions on its endpoints. Order's
inbound API also remains open under its existing policy.

Order has an explicit inbound security policy even though its own API is still
open in this slice. This is intentional: the OAuth2 client dependency is needed
for outbound tokens, but it also enables Spring Security. Without an explicit
policy, Spring Boot applies browser defaults and redirects API callers to
`/login`. The Order policy permits API requests and disables CSRF because this
service is not using browser sessions; it does not disable the separate
outbound bearer-token interceptor.

```dotenv
INTERNAL_AUTH_ENABLED=true
INTERNAL_AUTH_REGISTRATION_ID=inventory-client
INTERNAL_AUTH_CLIENT_ID=order-service
INTERNAL_AUTH_CLIENT_SECRET=<client-secret>
INTERNAL_AUTH_TOKEN_URI=<provider-token-uri>
INTERNAL_AUTH_SCOPE=inventory.write
INTERNAL_AUTH_PAYMENT_REGISTRATION_ID=payment-client
INTERNAL_AUTH_PAYMENT_SCOPE="payment.read payment.write"
```

The existing registration ID and scope settings continue to configure Inventory.
The Payment settings have the defaults shown above, so the current local `.env`
does not need new entries unless those defaults must be overridden. Both local
and AWS Compose forward the new settings to Order. AWS identity-provider setup
and scope values still require deployment-specific configuration.

In the Keycloak Admin Console, assign `inventory.write`, `payment.read` and
`payment.write` to `order-service` as **Optional** client scopes. Enable
**Include in token scope** for each scope. Keep `payment.capture` and
`payment.refund` unassigned to Order for this workflow.

Optional assignment lets Order explicitly request the relevant scopes for each
registration. Default client scopes are still included automatically. These
registrations share one credential, so they separate normal token requests and
caching without creating separate service identities or enforcing token audience.

Inventory requires the `inventory.write` scope for reservation and release.
The application security flag and issuer URI must also be enabled for
Inventory:

```dotenv
APP_SECURITY_ENABLED=true
APP_SECURITY_JWT_ISSUER_URI=<issuer-uri>
```

Keep both flags disabled until the identity-provider client is configured.
Otherwise the Order Saga would send unauthenticated calls to a protected
Inventory Service.

## Hands-on verification

First prove that Inventory rejects unauthenticated writes:

```bash
curl -i -X POST http://localhost:8082/api/inventory \
  -H 'Content-Type: application/json' \
  -d '{"productId":999}'
# Expected: 401 Unauthorized
```

Then run the Order Saga:

```bash
curl -i -X POST http://localhost:8083/api/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: service-auth-saga-001' \
  -d '{"productId":3,"quantity":1}'
# Expected: 201 Created and status CONFIRMED
```

The second test demonstrates the complete boundary: Order obtains a
client-credentials token, sends it to Inventory, Inventory validates the
`inventory.write` scope, and the Saga completes its reservation step.

If the Saga returns `403 Forbidden` while direct unauthenticated Inventory
writes return `401`, the token was probably accepted but does not contain the
required scope. In the local Keycloak Admin Console:

1. Open realm `ecommerce` and go to **Client scopes**.
2. Create or open the `inventory.write` client scope using the OpenID Connect
   protocol.
3. Open **Clients → order-service → Client scopes**.
4. Assign `inventory.write` as an **Optional** client scope and enable
   **Include in token scope**. Order explicitly requests this scope.
5. Confirm that the `order-service` client has **Client authentication** and
   **Service accounts roles** enabled.

The request asks Keycloak for `inventory.write`, but the provider will only
place an allowed scope in the token when the client is permitted to use it.
After changing the client scope, restart Order or wait for the cached token to
expire, then repeat the Saga with a new idempotency key.

The earlier Inventory-only fix used a Default scope assignment and was verified
locally by restarting Order and inspecting a newly issued machine token. Its
claims included:

```json
{"scope":"inventory.write email profile","azp":"order-service"}
```

The subsequent Saga returned `201 Created` with `status: CONFIRMED`.

For a hands-on check, inspect only the token claims locally and never paste the
token or client secret into chat:

```bash
# The decoded payload should contain inventory.write in the `scope` claim.
printf '%s' "$TOKEN" | cut -d. -f2 | base64 -D 2>/dev/null | jq
```

Spring converts that scope into the authority `SCOPE_inventory.write`, which is
what Inventory checks on its reserve and release endpoints.

## Verifying the separate Payment token registration

The new outbound wiring requires a rebuild of Order. Runtime verification of
this change is pending. For the local hands-on exercise, rebuild only Order
and leave its running dependencies in place.

```bash
docker compose --env-file .env up -d --build --no-deps order-service
curl -fsS --connect-timeout 3 --max-time 5 http://127.0.0.1:18083/actuator/health
```

Once health reports `UP`, submit a local test order with a previously unused
idempotency key and an in-stock product. This creates a test order, reserves
stock and authorizes a simulated payment. A successful response should be
`201` with `CONFIRMED`. Repeat that request with the same key to check replay.

This is a regression check of the Saga and token acquisition. Payment's rejection
of missing or insufficient scopes must be tested after its resource-server
security is implemented. Use curl for the API checks and the Keycloak Admin
Console for provider changes. Keep credentials and access tokens out of output.
