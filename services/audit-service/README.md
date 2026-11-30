# audit-service

> Read-only central journal of every domain event.

## Overview
- **Port:** 8092
- **Database:** H2 in memory (recreated on every start)
- **Depends on:** Config Server (8888), Eureka (8761), Kafka (9092)

## Endpoints
`GET /api/audit?entityType=payment&entityId=42&limit=10` returns traces newest first.
Filters are optional and the limit defaults to 50 (maximum 200).
See `contracts/openapi/audit-service.yaml`.

## Kafka
Consumes versioned domain events on `ticketflow.*` with group `audit-service`.
The compacted booking status snapshot and Kafka tombstones are skipped.
The database enforces uniqueness of `eventId`. After two retries, unprocessable
messages are logged by topic, partition and offset for manual replay.
Standalone H2 is in memory by default. Compose persists audit rows across restarts
so the deduplication state survives alongside the Kafka offsets.

## Run
Start Config Server, Eureka and Kafka first, then:

```powershell
docker compose -f infra/docker-compose.yml up kafka-init
.\mvnw.cmd -pl services/audit-service -am spring-boot:run
```

Inside Docker Compose, set `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`.

## Tests

```powershell
.\mvnw.cmd -pl services/audit-service -am verify
```
