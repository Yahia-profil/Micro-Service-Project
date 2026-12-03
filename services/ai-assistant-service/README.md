# ai-assistant-service

> Support assistant for catalogue and bookings, without direct database access.

## Overview
- **Port:** 8093
- **Database:** H2 in memory (recreated on every start)
- **Depends on:** Config Server (8888), Eureka (8761), Kafka (9092)

## Endpoints
`POST /api/assistant/ask` answers questions about the public catalogue.
The catalogue and booking lookups use OpenFeign with Eureka, short HTTP
timeouts and a Resilience4j circuit breaker. Both calls are read-only.
`GET /api/assistant/bookings/{bookingId}/status` returns the status to the owner.
Enable it with `ASSISTANT_ENABLED=true`, `ASSISTANT_BOOKING_LOOKUP_ENABLED=true`,
`ASSISTANT_AUTH_ISSUER_URI` and `ASSISTANT_AUTH_AUDIENCE`. Clients must present
a bearer token from the configured issuer, with the configured audience and
a numeric `customer_id` assigned by the issuer. Booking data never goes to the
LLM. See `contracts/openapi/ai-assistant-service.yaml`.

## Kafka
Naming, partitions, keys and consumer group are defined in
`docs/equipe/02-kafka-et-topics.md`. This service uses `ai-assistant-service` as its group id.

## Run
Start Config Server, Eureka and Kafka first, then:

```powershell
docker compose -f infra/docker-compose.yml up -d kafka
.\mvnw.cmd -pl services/ai-assistant-service -am spring-boot:run
```

Inside Docker Compose, set `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`.

## Tests

```powershell
.\mvnw.cmd -pl services/ai-assistant-service -am verify
```
