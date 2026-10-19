# api-gateway

> The single entry point of TicketFlow: every client call goes through it.

## Concept illustrated
A Spring Cloud Gateway sits in front of the business services. It matches the
incoming request against a route (a **predicate**), then forwards it to the
target **URI**, optionally transforming it with a **filter**. Clients never talk
to `customer-service` directly, so routing rules, rewriting, rate limiting and
cross-cutting concerns live in one place.

## Overview
- **Port:** 8080
- **Type:** reactive (WebFlux + Reactor Netty), no database
- **Routes to:** `customer-service` on 8081

| Public path | Forwarded to | Predicate | Filter |
|---|---|---|---|
| `/api/customers/**` | `/api/customers/**` | `Path` | none |
| `/customers` | `/api/customers` | `Path` | `SetPath` |
| `/customers/{id}` | `/api/customers/{id}` | `Path` | `RewritePath` |

Both rewrites are needed. `RewritePath` captures the remainder of the path, so
it works for `/customers/1` but leaves a trailing slash on the bare
`/customers` (`/customers/?(?<rest>.*)` does not help: `.*` always matches the
empty string). That case is handled by `SetPath`, which replaces the whole
path at once. Route order matters, since `/customers/**` also matches
`/customers`.

## Run locally
Start `customer-service` first, then:

    ./mvnw -pl services/api-gateway spring-boot:run

    curl -i localhost:8080/api/customers
    curl -i localhost:8080/customers
    curl -i localhost:8080/customers/1

All three answers come from `customer-service`; the last two are rewritten on
the fly. Inspect the routing table with:

    curl localhost:8080/actuator/gateway/routes

## Run with Docker
    docker compose -f infra/docker-compose.yml up --build

Compose overrides `CUSTOMER_SERVICE_URI` with `http://customer-service:8081`,
because inside a container `localhost` is the container itself, not its
neighbour. That is why the URI is externalised in `application.properties`.

## Exercise
1. Add a route that prefixes every response with a header, using
   `AddResponseHeader=X-Gateway, api-gateway`. Then read it back with
   `curl -i`.
2. Point the second route at a wrong port and observe the `503`. What does a
   gateway return when a downstream service is down, and why is that not the
   same code as a `404` coming from the service itself?
3. Stop `customer-service` while the gateway is up: the gateway stays
   available and only the proxied call fails. Why is this one of the main
   reasons to use a gateway?

## Common pitfalls
- **Version drift.** Spring Cloud 2025 renamed both the starter
  (`spring-cloud-starter-gateway` → `spring-cloud-starter-gateway-server-webflux`)
  and every property (`spring.cloud.gateway.*` →
  `spring.cloud.gateway.server.webflux.*`). A configuration copied from an
  older tutorial is silently ignored: the route simply never matches, and you
  get a `404` from the gateway itself.
- **Never add `spring-boot-starter-web`** to this module. Tomcat and the
  reactive gateway cannot start in the same application context.
- A path copied from an old example (`spring.cloud.gateway.routes[0]`) does not
  fail loudly. If `/actuator/gateway/routes` returns an empty array, the
  property prefix is wrong.
- In a `.properties` file a backslash is an escape character, so regex-based
  filters must be written with care (`\\` produces a single `\`).