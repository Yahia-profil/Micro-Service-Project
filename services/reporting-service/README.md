# reporting-service

> Sales and occupancy reporting built from domain events.

## Overview
- **Port:** 8091
- **Database:** H2 in memory (recreated on every start)
- **Depends on:** Config Server (8888), Eureka (8761), Kafka (9092)

## Endpoints
To be filled while the service is built. The contract lives in
`contracts/openapi/reporting-service.yaml` and is merged before the code.

## Kafka
Naming, partitions, keys and consumer group are defined in
`docs/equipe/02-kafka-et-topics.md`. This service uses `reporting-service` as its group id.

## Run
Start Config Server, Eureka and Kafka first, then:

```powershell
docker compose -f infra/docker-compose.yml up -d kafka
.\mvnw.cmd -pl services/reporting-service -am spring-boot:run
```

Inside Docker Compose, set `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`.

## Tests

```powershell
.\mvnw.cmd -pl services/reporting-service -am verify
```