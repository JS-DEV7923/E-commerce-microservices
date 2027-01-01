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

Payment now enforces endpoint scopes when `APP_SECURITY_ENABLED=true`, as
described below. Order now has an optional inbound JWT policy with role-based
read and create permissions, described below.

Order's inbound and outbound authentication are separate. Its resource-server
policy validates user bearer tokens for the Order API, while its OAuth2 client
registrations continue to obtain machine tokens for Inventory and Payment.
The API disables form login and sessions, so missing or invalid inbound tokens
produce API responses instead of browser redirects to `/login`.

```dotenv
INTERNAL_AUTH_ENABLED=true
INTERNAL_AUTH_REGISTRATION_ID=inventory-client
INTERNAL_AUTH_CLIENT_ID=order-service
INTERNAL_AUTH_CLIENT_SECRET=<client-secret>
INTERNAL_AUTH_TOKEN_URI=<provider-token-uri>
INTERNAL_AUTH_SCOPE=inventory.write
INTERNAL_AUTH_PAYMENT_REGISTRATION_ID=payment-client
INTERNAL_AUTH_PAYMENT_SCOPE="payment.read payment.write"
APP_SECURITY_ENABLED=true
APP_SECURITY_JWT_ISSUER_URI=<issuer-uri>
ORDER_SECURITY_JWT_AUDIENCE=order-service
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
caching without creating separate service identities. Payment separately
enforces its configured audience on inbound tokens.

Inventory requires the `inventory.write` scope for reservation and release.
The application security flag and issuer URI must also be enabled for
Inventory:

```dotenv
APP_SECURITY_ENABLED=true
APP_SECURITY_JWT_ISSUER_URI=<issuer-uri>
INVENTORY_SECURITY_JWT_AUDIENCE=inventory-service
```

Keep both flags disabled until the identity-provider client is configured.
Otherwise the Order Saga would send unauthenticated calls to a protected
Inventory Service, or Order would accept unauthenticated inbound requests.

## Order inbound API security

When `APP_SECURITY_ENABLED=true`, Order validates JWT signature, issuer,
expiration and the `order-service` audience. Its role converter accepts
Keycloak realm roles from `realm_access.roles` and Cognito groups from
`cognito:groups`.

| Method and path | Required role |
|---|---|
| `GET /api/orders` | `VIEWER`, `OPERATOR` or `ADMIN` |
| `GET /api/orders/{id}` | `VIEWER`, `OPERATOR` or `ADMIN` |
| `POST /api/orders` | `OPERATOR` or `ADMIN` |

Viewers can inspect orders but cannot start a Saga because order creation
changes inventory and payment state. Health and Prometheus remain readable for
monitoring. The flag defaults to false until the provider, audience mapper and
user role claims are configured.

For local Keycloak, add an Audience mapper to the client scope used by the
operator and viewer access tokens. Set **Included Custom Audience** to
`order-service`, enable **Add to access token**, and leave **Add to ID token**
off. The token must also contain the appropriate `operator`, `viewer` or
`admin` realm role. Use the Keycloak Admin Console for this configuration.

### Order runtime verification — 2026-12-31

Local curl checks produced the following results. Viewer/operator results and
the replay comparison were reported by the user during the hands-on exercise.

| Check | Observed result |
|---|---|
| Order health, readiness and Prometheus endpoint | 200 |
| Order list/detail without a token | 401 |
| Create without a token | 401; database check found zero orders for the test key |
| Malformed bearer token | 401 |
| Inventory or Payment machine token sent to Order | 401 |
| Viewer lists orders | 200 |
| Viewer creates an order | 403 |
| Operator creates an order | 201 |
| Operator repeats the same key and body | Same order and payment IDs |

Prometheus reported all four service targets up during the autonomous checks.
The role checks cover the current shared order-list policy, not per-customer
ownership isolation. They do not verify the AWS Cognito deployment or every
possible token-validation failure.

The first attempted operator POST returned 403 because the viewer token had
accidentally been copied into `OPERATOR_TOKEN`. The user corrected the copied
token and the POST returned 201 without any application or role-policy change.
Shell variable names do not confer permissions: Order evaluates claims in the
signed token. Suggested diagnosis is to inspect only selected claims locally
(`preferred_username`, `aud`, `realm_access.roles`), never publish the token,
and distinguish authentication failure (401) from insufficient permissions
(403). A legitimate 403 does not by itself establish a defect in the policy.

Inventory also validates that the token's `aud` claim contains
`inventory-service`. Its audience setting is service-specific so one Compose
environment cannot accidentally configure Payment and Inventory with the same
audience. Configure an Audience mapper on the `inventory.write` client scope in
Keycloak with **Included Custom Audience** set to `inventory-service` and
**Add to access token** enabled.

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

The outbound wiring requires a rebuild of Order. The user verified the local
Saga with key `payment-client-auth-saga-001`: order 59 was CONFIRMED with payment
`bfdc2bda-609a-4ed0-a574-2d91f3a1073f`. Repeating the request returned the same
order and payment IDs. This verified the replay response before enabling
Payment's inbound security. For the local hands-on exercise, rebuild only Order
and leave its running dependencies in place.

```bash
docker compose --env-file .env up -d --build --no-deps order-service
curl -fsS --connect-timeout 3 --max-time 5 http://127.0.0.1:18083/actuator/health
```

Once health reports `UP`, submit a local test order with a previously unused
idempotency key and an in-stock product. This creates a test order, reserves
stock and authorizes a simulated payment. A successful response should be
`201` with `CONFIRMED`. Repeat that request with the same key to check replay.

This is a regression check of the Saga and token acquisition. Use curl for API
checks and the Keycloak Admin Console for provider changes. Keep credentials
and access tokens out of output.

## Payment resource-server security

Payment validates bearer JWT signatures, issuer and lifetime using the provider's
discovered public keys. Spring maps token scope values to `SCOPE_` authorities.
The following rules apply when `APP_SECURITY_ENABLED=true`:

| Method and path | Required scope |
|---|---|
| `GET /api/payments/{id}` | `payment.read` |
| `POST /api/payments` | `payment.write` |
| `POST /api/payments/{id}/authorize` | `payment.write` |
| `POST /api/payments/{id}/capture` | `payment.capture` |
| `POST /api/payments/{id}/refund` | `payment.refund` |

Missing or invalid tokens receive 401; valid tokens without the required scope
receive 403. Other routes are denied. Health (including readiness/liveness) and
Prometheus GET endpoints remain readable, with network access controlled by the
deployment. Internal error dispatches are permitted so application errors retain
their original response.

The API uses stateless authentication, disables form login and HTTP Basic, and
disables CSRF because credentials are supplied explicitly through bearer headers
rather than browser cookies. It does not create a login session. The existing
rollout flag defaults to false, which permits requests without JWT validation.
Both Compose configurations pass the shared security flag and issuer to
Payment and Inventory. Each service receives its own audience setting;
rebuilding/recreating that service activates the environment settings.

Scope authorization is not ownership authorization: `payment.read` permits
reading any payment ID. Payment also requires the configured audience value in
the token's `aud` claim; it defaults to `payment-service` and is configurable
through `PAYMENT_SECURITY_JWT_AUDIENCE`. Cognito scope naming, audience claims and
provider configuration must be aligned before AWS enablement.

### Hands-on verification

With the local provider configured and the shared flag enabled, rebuild Payment:

```bash
docker compose --env-file .env up -d --build --no-deps payment-service
curl -i --connect-timeout 3 --max-time 5 http://127.0.0.1:18084/actuator/health
curl -i --connect-timeout 3 --max-time 5 \
  http://127.0.0.1:8084/api/payments/bfdc2bda-609a-4ed0-a574-2d91f3a1073f
```

Expect health 200/UP and the unauthenticated payment lookup 401. Confirm
Prometheus still scrapes Payment successfully. Then submit a new local test
order through Order and expect 201/CONFIRMED; repeat its key to verify replay.

For permission checks, use a valid token with `payment.read payment.write`:
lookup should return 200, while capture and refund should return 403. These
checks exercise JWT handling beyond compilation. Obtain
or configure tokens through the agreed hands-on flow, using the Keycloak Admin
Console for administration, and never paste token values into documentation.

### Verified local results — 2026-12-30

After enabling Payment security, the user reported a new Saga returning
201/CONFIRMED with a payment ID. Direct curl checks then verified:

| Check | Actual HTTP status |
|---|---|
| Management health | 200 |
| Payment lookup without a token | 401 |
| Existing payment lookup with `payment.read` and `aud=payment-service` | 200 |
| Capture without `payment.capture` | 403 |
| Refund without `payment.refund` | 403 |

The test used Order's existing client credentials to obtain a real access token
from the configured token endpoint. Granted scopes were `email profile
payment.read payment.write`; capture/refund were absent. The denied POSTs used
an all-zero dummy payment UUID, so no real payment was captured or refunded.
Credentials and tokens were kept in memory and excluded from diagnostic output.

The initial manual request returned `invalid_token` / `Bearer token is malformed`
because the Admin Console's evaluation JSON was used as the bearer value.
That JSON is a claims preview, not the encoded signed access token required by
the API. Obtain the actual `access_token` through an OAuth flow; do not manually
encode the preview. Authentication must succeed before a 403 scope check is
meaningful.

The audience mapper was then configured on the four Payment client scopes in
Keycloak. Each mapper adds the custom audience `payment-service` to the access
token and is enabled for access tokens only. Payment's decoder now combines the
standard issuer, signature and lifetime validators with an audience validator.
If the token is valid but lacks `aud=payment-service`, Payment returns 401 before
scope authorization.

Inventory audience validation was subsequently configured with an Audience
mapper on `inventory.write`, using custom audience `inventory-service`. The
Inventory decoder applies the same issuer, signature, lifetime and audience
validation pattern. A fresh Saga then returned `201 Created` with
`status: CONFIRMED` for order `62` and payment
`c9eeaa7c-4d08-4c3f-ba03-02c3a40c6034`, confirming that Order's token was
accepted by both protected services.

The Mac diagnostic also could not resolve `host.docker.internal`, which Order
uses from inside Docker. Curl's per-request `--resolve` option mapped that host
and token-endpoint port to `127.0.0.1`, preserving the original URL/Host header.
No system DNS, Keycloak settings, application code or real payment data needed
changing to complete these checks. Prometheus scraping remains a separate check.

## Local Keycloak with Docker Compose

The local `identity` profile runs Keycloak `26.8.4` in development mode on
`127.0.0.1:8180`. The external volume `ecommerce-keycloak-data` is mounted at
`/opt/keycloak/data` to retain the existing embedded database. AWS uses Cognito
and does not start this container. Development mode and the embedded database
are intended for local use only.

### Start and inspect

For the first migration from the standalone container, stop it before starting
Compose. Both containers must never write to the same embedded database at once.
Back up the volume before migration if it contains data you need to retain.

```bash
docker stop ecommerce-keycloak
docker compose --profile identity up -d keycloak
docker compose --profile identity ps keycloak
```

Open http://localhost:8180/admin/ and verify the `ecommerce` realm, users,
roles and clients. For subsequent starts, use the Compose `up` command above.
The existing volume must be present because it is declared external. A fresh
machine needs a separately provisioned volume and realm configuration.

### Verify and troubleshoot

Check the four service management endpoints using ports 18081 through 18084.
In Postman obtain an operator access token and submit `POST /api/orders` on
port 8083 with a fresh `Idempotency-Key` and a valid product. Expect 201 and
`CONFIRMED`. Repeat the same body and key and check that the order and payment
IDs match. Keep tokens out of logs and documentation.

If port 8180 is occupied, check whether the standalone container is still
running. If login works but APIs return 401, check the token issuer, audience
and expiry against the service configuration. A 403 indicates the authenticated
caller lacks the required permission. Service-to-service calls also require
the configured client scopes.

### Roll back to the standalone container

Stop the Compose container first, then start the retained standalone container.
The volume remains in place.

```bash
docker compose --profile identity stop keycloak
docker start ecommerce-keycloak
```

Avoid removing the volume while either setup relies on its data.

## AWS Cognito deployment

AWS uses a Cognito user pool for authentication. Local development continues
to use Keycloak. The services validate signed access tokens against the
configured issuer's public keys. Cognito validation also checks `token_use`
and the configured app client IDs. User groups provide application roles,
while OAuth scopes authorize service-to-service calls.

### Configure in the AWS Management Console

1. Open **Amazon Cognito → User pools** in the deployment region. Create or
   select the application pool and record its pool ID and issuer URL.
2. Under **App clients**, configure a public user client for interactive login.
   Enable the intended OAuth flow and register the exact callback URL used by
   the client. Authorization code with PKCE is appropriate for public clients.
3. Under **Groups**, create `operator` and `viewer` and assign test users to
   the appropriate group. Order maps these claims to application roles.
4. Under **Resource servers**, configure the custom scopes
   `inventory-service/write`, `payment-service/read` and
   `payment-service/write` using their respective resource server identifiers
   and scope names.
5. Configure a separate confidential app client for Order's machine identity.
   Enable client credentials and allow only the scopes needed for the Saga.
   The machine client obtains access tokens from the pool domain's
   `/oauth2/token` endpoint.

The user client identifies interactive callers. The machine client lets Order
reserve inventory and authorize payments on behalf of the workflow. Its
credentials must remain private.

### Configure deployment

Use `documents/examples/cognito-aws.env.example` as the reference for the
application EC2 `.env`. Fill in the pool issuer, allowed client IDs, provider
settings, token endpoint and scopes. Never commit `.env` or client secrets.

Store the machine client ID and secret in AWS Secrets Manager using the
expected deployment secret format. Grant the application EC2 instance role
read access to that specific secret. Set the GitHub Actions repository variable
`ORDER_COGNITO_SECRET_ID` to the secret identifier for the deployment. The
deployment retrieves the credentials using the instance role. Restrict
secret access and avoid printing the resolved environment in logs.

### Verify the deployment

After deployment, check service health and use a fresh user access token in
Postman. Keep token values out of logs and documentation.

| Request | Expected result |
|---|---|
| Order API without a token | 401 |
| Viewer lists orders | 200 |
| Viewer creates an order | 403 |
| Operator creates an order with an in-stock product | 201 and CONFIRMED |
| Operator repeats the same body and idempotency key | Same order and payment IDs |

Verify the order and payment rows in their respective databases. A confirmed
order should reference the authorized payment. Inspect the inventory reservation
as well. Use a fresh idempotency key for a new test order because it reserves
stock and authorizes a simulated payment.

### Troubleshooting

- For 401, check issuer, expiry, token type and allowed app client ID. Send the
  encoded access token in the bearer header. Never share the token itself.
- For 403, check the user's group or the machine token's granted scopes.
  Confirm the correct token was copied and obtain a fresh one after changes.
- For a failed Saga, check Order and dependent service logs for token endpoint
  errors. Verify the machine client has the required scopes and the EC2 role
  can read the configured secret. Inspect logs without exposing credentials.
- If services fail during startup, check EC2 memory and kernel OOM logs. A
  previous deployment on `t4g.small` experienced a global out-of-memory kill.
  After resizing to `t4g.medium`, all four health endpoints reported UP.
