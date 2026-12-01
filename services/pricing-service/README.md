# pricing-service

`POST /api/pricing/quote` previews the discount without spending the promotion.
Redemption is handled by `POST /internal/pricing/promos/redeem`. This endpoint is
disabled unless `PRICING_REDEMPTION_TOKEN` contains at least 32 characters. Give
that token only to the booking backend, which must verify the booking is eligible
and supply its authoritative price and quantity. The gateway must not route this
internal path. Booking does not call it in this change.

Each successful redemption is limited to one per booking. An identical replay
returns the stored result, while a conflicting key or booking returns 409.
Kafka publication uses the recorded event UUID, the promotion code as the key
and the shared `payload` envelope. Failed sends are retried until acknowledged.
In-memory H2 retains pending messages only for the lifetime of the process.

> Promo codes and price calculation for the booking flow.

## Overview
- **Port:** 8090
- **Database:** H2 in memory (recreated on every start)
- **Depends on:** Config Server (8888), Eureka (8761), Kafka (9092)

## Endpoints
To be filled while the service is built. The contract lives in
`contracts/openapi/pricing-service.yaml` and is merged before the code.

## Kafka
Naming, partitions, keys and consumer group are defined in
`docs/equipe/02-kafka-et-topics.md`. This service uses `pricing-service` as its group id.

## Run
Start Config Server, Eureka and Kafka first, then:

```powershell
docker compose -f infra/docker-compose.yml up -d kafka
.\mvnw.cmd -pl services/pricing-service -am spring-boot:run
```

Inside Docker Compose, set `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`.

## Tests

```powershell
.\mvnw.cmd -pl services/pricing-service -am verify
```
