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
