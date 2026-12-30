# Interview Learning Note — STAR: Debugging Order Service `302 /login`

## Situation

I was adding service-to-service authentication to an e-commerce microservices
application. The Order Service calls Inventory Service as part of an Order Saga.

For the internal call, I added Spring OAuth2 client support so Order could use
the client-credentials grant and send a bearer token to Inventory. Inventory was
configured as a JWT resource server and protected its reservation endpoints with
the `inventory.write` scope.

During the first end-to-end test, I sent a normal JSON request to Order:

```bash
curl -i -X POST http://localhost:8083/api/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: service-auth-saga-001' \
  -d '{"productId":3,"quantity":1}'
```

Instead of a JSON API response, I received:

```text
HTTP/1.1 302
Location: /login;jsessionid=...
Set-Cookie: JSESSIONID=...
```

That was unexpected because Order is a stateless JSON API, not a browser-login
application.

## Task

I needed to determine why Order was redirecting an API request to `/login`, fix
the issue without removing outbound OAuth2 support, and prove that the Order
Saga could still communicate with the protected Inventory Service.

The fix also had to preserve the existing local learning workflow and avoid
mistaking a runtime/container problem for a source-code problem.

## Action

### 1. Compared the neighboring service response

I first tested an unauthenticated Inventory write:

```bash
curl -i -X POST http://localhost:8082/api/inventory \
  -H 'Content-Type: application/json' \
  -d '{"productId":999}'
```

Inventory correctly returned:

```text
HTTP/1.1 401
```

This showed that Inventory's resource-server security was working. The `302`
was specific to Order's inbound request handling, not a general Keycloak,
Docker or network failure.

### 2. Ruled out stale runtime code

Because an earlier project issue had involved stale containers, I inspected the
running Order container instead of assuming the source tree was running.

I verified that:

- Docker was forwarding port `8083` to the Order container;
- `ecommerce-order-service` was running;
- the container had been created recently;
- it was using the current locally built Order image;
- `INTERNAL_AUTH_ENABLED=true` was present in its environment.

This ruled out an old container as the cause.

### 3. Inspected the Order dependencies

The Order `pom.xml` contained:

```xml
<artifactId>spring-boot-starter-oauth2-client</artifactId>
```

I had added this dependency for outbound Order-to-Inventory authentication.
However, it also brings Spring Security onto the classpath.

Order had no explicit inbound `SecurityFilterChain`. Therefore Spring Boot
applied Spring Security's default browser-oriented configuration. That default
configuration created session behavior and redirected unauthenticated requests
to `/login`.

The important distinction was:

```text
Inbound:  caller -> Order API
Outbound: Order -> Inventory API
```

I needed OAuth2 client behavior for the outbound direction, but the dependency
had unintentionally changed the inbound direction too.

### 4. Used the HTTP response clues

The response made the root cause clearer:

| Evidence | Interpretation |
|---|---|
| `302` | The request was redirected instead of handled as a normal API request |
| `Location: /login` | Browser-style login behavior was active |
| `JSESSIONID` | Session-based web security was involved |

This was different from the other security statuses:

- `401`: credentials are missing or invalid;
- `403`: authentication succeeded but permission is insufficient;
- `5xx`: application or downstream failure;
- `302 /login`: browser login defaults are intercepting the API request.

### 5. Implemented the smallest fix

I added:

```text
order-service/src/main/java/com/ecommerce/order/security/SecurityConfig.java
```

The configuration explicitly:

- permits the current inbound Order API;
- disables CSRF because this API is stateless and does not use browser sessions;
- leaves the OAuth2 client manager and bearer-token interceptor available for
  outbound Inventory calls.

This was deliberately an inbound policy fix. I did not remove the OAuth2 client
dependency just to hide the symptom.

### 6. Rebuilt and recreated the running service

I validated the module:

```bash
./mvnw -B clean verify
```

The build and application test passed. I then rebuilt and recreated only the
Order container:

```bash
docker compose --env-file .env up -d --build --force-recreate order-service
```

Finally, I checked the container logs to confirm that Order started on ports
`8083` and `18083`.

## Result

The `302 /login` response was resolved. The next Saga request no longer stopped
at Order's inbound security filter. It progressed to the downstream call and
returned:

```text
HTTP/1.1 502
message: A dependent service could not complete the request.
```

Order logs then showed that Inventory returned:

```text
403 Forbidden
```

This was a separate, later-stage issue: the machine token was accepted, but it
did not contain the required `inventory.write` authority. The debugging result
therefore became:

```text
302 /login -> Order's inbound Spring Security default was wrong
403 Forbidden -> Inventory authenticated the request but rejected its scope
```

I resolved the `403` by assigning `inventory.write` as a Default client scope
for the `order-service` client in Keycloak. I restarted Order to discard its
cached token and verified that the new token contained:

```json
{"scope":"inventory.write email profile","azp":"order-service"}
```

I then retried with a new idempotency key. The Saga returned `201 Created` and
`status: CONFIRMED`. Database verification showed the idempotency record was
`COMPLETED`, the payment was `AUTHORIZED`, and the Inventory reservation was
`RESERVED`.

## Short interview answer

> I received a `302 /login` from a JSON POST to Order Service while adding
> service-to-service OAuth2. I first compared the response with Inventory,
> which correctly returned `401`, and then inspected the Docker container to
> rule out stale code. I found that Order's OAuth2 client dependency had brought
> Spring Security onto the classpath, but Order had no explicit inbound security
> policy. Spring Boot therefore applied browser login defaults and redirected
> the API request. I fixed it by adding an explicit stateless API
> `SecurityFilterChain` that permits the current Order API while preserving the
> outbound bearer-token interceptor. After rebuilding the container, the `302`
> disappeared and the request reached Inventory, where a separate `403` exposed
> a missing Keycloak scope assignment. I corrected that client scope and
> verified the final Saga state in all three service-owned databases.

## Lessons learned

- Dependencies can change runtime behavior through auto-configuration.
- Always inspect status codes, headers and cookies, not just the response body.
- Check the running image and environment before changing source code.
- Keep inbound API security separate from outbound service authentication.
- A changed error can show that a request has progressed farther through the
  system.
- Verify distributed changes with HTTP responses and service logs.

## Suggested commit message

```text
fix(order): prevent OAuth2 client from enabling browser login defaults
```
