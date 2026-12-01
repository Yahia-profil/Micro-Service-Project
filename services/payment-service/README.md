# payment-service

> Simulated, idempotent payment provider with approved, declined and unavailable outcomes.

## Overview
- **Port:** 8084
- **Database:** H2 in memory (recreated on every start)
- **Depends on:** Config Server (8888), Eureka (8761), Kafka (9092)

## Endpoints
- `POST /api/payments` returns 201 for a new payment, 200 on an equivalent replay,
  or 409 when the key was previously used with different inputs.
- `GET /api/payments/{id}` reads a payment. `GET /api/payments?bookingId=12` lists
  the booking's payments, newest first.
- `forceOutcome` supports APPROVED (default), DECLINED, and UNAVAILABLE.
  See `contracts/openapi/payment-service.yaml`.

## Kafka
APPROVED publishes `ticketflow.payment.succeeded`. DECLINED and UNAVAILABLE publish
`ticketflow.payment.failed`, with the specific outcome in `payload.status`.
The payment row stores its event until the broker acknowledges it. Retries preserve
the UUID and use bookingId as the key. HTTP replays add no event.
Standalone H2 is in memory by default. Compose keeps payments and pending events
in its named volume across restarts.

The internal `PUT /internal/payments/close-attempt` accepts the payment identity
and amount without a forced outcome. It returns the existing status, or records
a closed attempt and returns UNAVAILABLE. A delayed payment command with that
key then conflicts. Closing an unused attempt emits no Kafka event.

## Run
Start Config Server, Eureka and Kafka first, then:

```powershell
docker compose -f infra/docker-compose.yml up kafka-init
.\mvnw.cmd -pl services/payment-service -am spring-boot:run
```

Inside Docker Compose, set `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`.

## Tests

```powershell
.\mvnw.cmd -pl services/payment-service -am verify
```
