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

Order Service uses the OAuth2 client-credentials grant for Inventory Service.
When enabled, it obtains a machine token and sends it only to the Inventory
Service `reserve` and `release` endpoints.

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
```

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
4. Add `inventory.write` as a **Default** client scope, then save.
5. Confirm that the `order-service` client has **Client authentication** and
   **Service accounts roles** enabled.

The request asks Keycloak for `inventory.write`, but the provider will only
place an allowed scope in the token when the client is permitted to use it.
After changing the client scope, restart Order or wait for the cached token to
expire, then repeat the Saga with a new idempotency key.

This was verified locally by restarting Order and inspecting a newly issued
machine token. Its claims included:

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
