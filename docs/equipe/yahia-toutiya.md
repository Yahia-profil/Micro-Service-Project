# Yahia Toutiya — payment-service + audit-service (+ intégrateur)

Branche : `feature/payment-audit` · Ports : 8084 (payment), 8092 (audit) ·
Rôle en plus : intégrateur (squelette, contrats, Kafka, Compose, CI, merge).
Binôme de secours : Karim.

## 0. Contexte pour une IA (à copier-coller)

Colle tout le bloc ci-dessous dans la conversation avec l'IA, avant ta question.

```text
Tu m'aides sur un projet étudiant appelé TicketFlow. Voici tout le contexte. Ne propose rien
qui contredise ce qui suit ; si ma demande semble l'exiger, signale l'incohérence.

=== PROJET ===
TicketFlow : plateforme pédagogique de réservation de billets (événements, capacité limitée,
réservation avec attente de paiement, paiement simulé, notifications, assistant).
Monorepo Maven unique, microservices Spring Boot, une base H2 en mémoire par service.
Code : https://github.com/Yahia-profil/Micro-Service-Project (branche de travail : develop).
Config : https://github.com/Yahia-profil/ticketflow-config (branche main).
Chacun ne modifie que son périmètre ; tout est dans le même dépôt.

=== STACK (ne pas changer) ===
Java 21, Spring Boot 4.0.8, Spring Cloud 2025.1.2 via le BOM racine, Maven wrapper (mvnw).
Spring Web MVC, Data JPA, Validation, Actuator, Eureka client, Config client, OpenFeign,
Resilience4J. Kafka et Angular seront ajoutés par l'intégrateur.
H2 en mémoire : les données disparaissent à chaque redémarrage.
Pas de Lombok ni MapStruct : records, constructeurs et getters explicites.
Packages : com.ticketflow.<nomduservice> sans tiret (ex. com.ticketflow.paymentservice).

=== DÉJÀ LIVRÉ ET FIGÉ ===
config-server :8888, discovery-server :8761, api-gateway :8080,
customer-service :8081, event-service :8082 (capacité + reserve/release atomiques),
booking-service :8083 (idempotence, transitions, OpenFeign, circuit breaker).
Dans booking, le paiement est encore simulé localement par POST /api/bookings/{id}/payment
(outcome APPROVED|DECLINED|UNAVAILABLE) ; ce mode reste comme repli. Ces modules sont figés :
seul l'intégrateur peut les modifier.

=== ÉQUIPE ===
Yahia Toutiya : payment-service (8084), audit-service (8092) + intégrateur (seul à modifier
pom.xml racine, contracts/, infra/, gateway et les modules existants).
Karim Mekouar : ticket-service (8086), checkin-service (8087).
Saki Ayman : notification-service (8085), waitlist-service (8089) + lead frontend.
Zoubaidi Yazid : invoice-service (8088), reporting-service (8091).
Meriem El Bachir : ai-assistant-service (8093), pricing-service (8090) + ADR.

=== PÉRIMÈTRE DE LA PERSONNE QUE TU AIDES ===
Je suis Yahia Toutiya, intégrateur. Je dois livrer payment-service et audit-service, en plus
du socle technique de toute l'équipe.

TRAVAIL DÉTAILLÉ :
A. payment-service (port 8084), package com.ticketflow.paymentservice
- Endpoints : POST /api/payments, GET /api/payments/{id}, GET /api/payments?bookingId=.
- POST reçoit {bookingId, customerId, amount, idempotencyKey, forceOutcome?} et renvoie 201
  avec {id, bookingId, status, amount, providerRef, createdAt}.
  Rejeu même clé + même payload -> 200 avec le paiement existant ; payload différent -> 409.
- status APPROVED|DECLINED|UNAVAILABLE ; forceOutcome sert à la démo, défaut APPROVED ;
  amount doit être > 0.
- Entité Payment avec idempotencyKey unique. Publie ticketflow.payment.succeeded ou ticketflow.payment.failed.
- Brancher booking : PaymentClient Feign + circuit breaker, montant = booking.totalAmount,
  clé dérivée de la réservation ; garder payment.mode=local comme repli. Seul l'intégrateur
  modifie booking.
- Tests : rejeu, approved, declined, unavailable, conflit de clé, montant invalide.
B. audit-service (port 8092), package com.ticketflow.auditservice
- Consomme tous les événements de domaine ticketflow.* et stocke audit_entries
  (eventId unique, type, entityId, payload, occurredAt).
- GET /api/audit?entityType=&entityId=&limit= ; rejeu idempotent.
C. Intégrateur
- Créer develop depuis feature/step-08-resilience, les 10 modules vides qui démarrent, les
  contrats dans contracts/openapi, les topics Kafka `ticketflow.*` (noms stables, version dans l'enveloppe), l'outbox côté booking,
  infra/docker-compose.yml (profils core|full|stubs), la CI par module, CODEOWNERS et le
  template de PR. Merger les PR vers develop, puis develop -> main en fin de sprint.

=== CONVENTIONS OBLIGATOIRES ===
- Un service = un module services/<nom>, package com.ticketflow.<nom>, port fixe,
  spring.application.name = nom, spring.config.import=configserver:http://localhost:8888.
- Chaque service : Actuator, Eureka client, Validation, H2 + JPA, Dockerfile.
- Pas de module Java partagé : recopier localement les DTO utiles (records), avec
  @JsonIgnoreProperties(ignoreUnknown = true) sur les réponses.
- Appels distants : OpenFeign @FeignClient(name="<service>") sans url en dur, avec une
  propriété de contournement optionnelle (vide par défaut). Timeout + circuit breaker.
- Écritures idempotentes : clé unique en base ; rejeu même payload -> 200 avec l'existant ;
  même clé + payload différent -> 409.
- Erreurs : ProblemDetail (RFC 9457) dans les nouveaux services. Ne pas changer le format
  des erreurs de booking (corps vides exigés par les TP4/TP5).
- Tests : JUnit 5, @SpringBootTest + @AutoConfigureMockMvc pour les contrôleurs, clients
  distants remplacés par @MockitoBean. Chaque comportement et cas d'erreur testé.
- Config : aucun secret dans Git ; surcharge locale dans application-local.yml.
- Git : une branche par personne, PR vers develop, rebase avant push, un commit = un service.

=== INTERDITS (incohérences à éviter) ===
1. Ne pas modifier customer, event, booking, gateway, config, discovery, ni pom.xml racine,
   contracts/, infra/, .github/ (sauf moi, l'intégrateur).
2. Ne pas changer les ports ni les noms de services.
3. Ne pas créer de module de DTO partagé ; ne pas dupliquer la logique métier d'un autre service.
4. Ne jamais appeler un service par http://localhost:<port> en dur : Eureka + LoadBalancer.
5. Aucun retry automatique sur une écriture non idempotente (paiement, réservation).
6. Ne pas créer ni renommer de topic Kafka : les noms sont fixés par l'intégrateur.
7. Aucun secret, token ou clé dans Git.
8. Le frontend passe uniquement par le gateway (8080).
9. Ne jamais confirmer une réservation sans paiement approuvé.
10. Aucune dépendance synchrone vers un service optionnel (notification, ticket, invoice,
    waitlist, reporting, audit, ai) : ils sont en aval et ne bloquent jamais l'achat.

=== CE QUE J'ATTENDS DE TOI (IA) ===
- Réponds en français, code et identifiants en anglais.
- Ne propose que des changements dans le périmètre ci-dessus ; pour un changement de contrat,
  décris-le et arrête-toi (validation par l'intégrateur).
- Respecte ports, packages, endpoints et topics.
- Pour chaque fonctionnalité, fournis le code ET les tests.
- Si ma demande contredit une règle, dis-le et propose l'alternative conforme.
```

## 1. Mission

Tu livres le seul nouveau service sur le chemin critique (`payment`) et le journal
d'audit. Tu prépares aussi le terrain pour les autres : modules vides qui démarrent,
contrats, topics Kafka, Compose, CI. Personne d'autre ne touche aux fichiers partagés.

Ce que ça doit permettre : la réservation tient ses promesses (paiement, compensation)
et on peut raconter après coup tout ce qui s'est passé (audit).

## 2. Setup sur ta machine (jour 1)

Prérequis : Windows, JDK 21, Git, IntelliJ IDEA, Docker Desktop (utile plus tard).

```powershell
java -version      # doit afficher 21.x
git --version
```

Récupérer le projet et créer ta branche :

```powershell
git clone https://github.com/Yahia-profil/Micro-Service-Project.git
cd ticketflow
git checkout develop                 # si absente : git checkout -b develop origin/feature/step-08-resilience
git checkout -b feature/payment-audit
```

Lancer la base (un terminal par service, dans cet ordre) :

```powershell
# Terminal 1 — config (obligatoire en premier)
$env:CONFIG_GIT_URI="https://github.com/Yahia-profil/ticketflow-config.git"
.\mvnw.cmd -pl services/config-server spring-boot:run
```

```powershell
# Terminal 2 — découverte
.\mvnw.cmd -pl services/discovery-server spring-boot:run
```

```powershell
# Terminal 3 — catalogue
.\mvnw.cmd -pl services/event-service spring-boot:run
# Terminal 4 — réservations
.\mvnw.cmd -pl services/booking-service spring-boot:run
```

Vérifier : <http://localhost:8761> (Eureka, les 2 services doivent apparaître) et

```powershell
Invoke-RestMethod http://localhost:8082/api/events
Invoke-RestMethod http://localhost:8083/api/bookings
```

Le squelette des 10 modules existe déjà (voir §5) ; vérifie ton périmètre puis compile :

```powershell
.\mvnw.cmd -B -ntp -pl services/payment-service,services/audit-service -am verify
```

Kafka : conventions et topics sont figés (`docs/equipe/02-kafka-et-topics.md`), le broker
est dans `infra/docker-compose.yml` et les topics se créent avec `infra/kafka-init.ps1`.
Spring Kafka est déjà dans les modules ; il reste l'outbox côté `booking`.

## 3. payment-service (port 8084)

But : simuler un fournisseur de paiement, idempotent, avec trois issues.

| Méthode | URL | Rôle |
|---|---|---|
| POST | `/api/payments` | créer/rejouer un paiement |
| GET | `/api/payments/{id}` | consulter |
| GET | `/api/payments?bookingId=` | paiements d'une réservation |

Requête :

```json
{ "bookingId": 12, "customerId": 99, "amount": 500.00,
  "idempotencyKey": "book-12-pay", "forceOutcome": "APPROVED" }
```

Règles :
- `idempotencyKey` unique en base. Même clé + même payload → `200` avec le paiement
  existant. Même clé + payload différent → `409`.
- `status` ∈ `APPROVED | DECLINED | UNAVAILABLE`. `forceOutcome` sert à la démo ;
  par défaut `APPROVED`. `amount` doit être > 0.
- Chaque paiement publie `ticketflow.payment.succeeded` ou `ticketflow.payment.failed`.

Étapes :
1. Module Spring Boot (copie `booking-service` : pom, package, port).
2. Entité `Payment` + repo + service idempotent.
3. Contrôleur + handler d'erreurs (`409`, `400`).
4. Brancher `booking` : `PaymentClient` + breaker ; garder `payment.mode=local` comme
   repli quand le service est absent.
5. Tests : rejeu, approved, declined, unavailable, conflit de clé.

## 4. audit-service (port 8092)

But : journal central, en lecture seule, de tous les événements de domaine.

| Méthode | URL | Rôle |
|---|---|---|
| GET | `/api/audit?entityType=&entityId=&limit=` | rechercher des traces |

Étapes :
1. Consommateur Kafka sur les topics `ticketflow.*` du projet (booking, payment, ticket…).
2. Table `audit_entries` : `eventId` (unique), `type`, `entityId`, `payload`, `occurredAt`.
3. Idempotence : un événement rejoué ne crée pas de doublon.
4. API de recherche + tests (rejeu, filtre, limite).

Optionnel : purge par date, export CSV.

## 5. Rôle intégrateur (fait en grande partie, ça débloque tout le monde)

- `develop` est poussée et les 10 modules vides existent (Actuator, Eureka, config
  client, Kafka, H2, Dockerfile) ; `verify` passe sur les 17 modules.
- `contracts/README.md`, les stubs `contracts/openapi/*.yaml` et le schéma d'enveloppe
  sont en place ; les endpoints se détaillent avant leur implémentation.
- Topics Kafka `ticketflow.*` figés + reste l'outbox côté `booking`.
- `infra/docker-compose.yml` (Kafka inclus) : reste les profils `core`, `full`, `stubs`.
- CI, `CODEOWNERS` et template de PR sont en place ; vérifier la CI par module.
- Merge des PR vers `develop`, `develop → main` en fin de sprint.

## 6. Optionnel / bonus

- Métriques Micrometer par issue de paiement.
- Endpoint de santé du fournisseur simulé (`/actuator/health` détaillé).
- Pagination et filtres avancés sur l'audit.

## 7. Règles minimales

- Tu es le seul à modifier : `pom.xml` racine, `contracts/`, `infra/`, `.github/`,
  `services/api-gateway`, `services/config-server`, `services/discovery-server`,
  `services/event-service`, `services/booking-service`.
- Branche → PR vers `develop`, rebase avant push, un commit = un service.
- Config définitive dans le repo `ticketflow-config` ; localement, utilise
  `application-local.yml`.
- DoD : démarre seul, endpoints testés, erreurs testées, README, config, démo en 1 commande.

## 8. Démo de fin

```powershell
# paiement nominal
Invoke-RestMethod -Method Post http://localhost:8084/api/payments -ContentType application/json `
  -Body '{"bookingId":1,"customerId":99,"amount":500.00,"idempotencyKey":"demo-1"}'
# même requête : doit renvoyer le même paiement (pas de doublon)
# refus
-Body '{"bookingId":2,"customerId":99,"amount":500.00,"idempotencyKey":"demo-2","forceOutcome":"DECLINED"}'
# audit
Invoke-RestMethod "http://localhost:8092/api/audit?entityType=booking&limit=10"
```

## 9. Si tu bloques

- Contrat, port, topic, config repo : c'est toi.
- Bloqué plus d'une heure sur Kafka ou Compose : tranche, documente le contournement
  (mode `local`) et passe à la suite ; ne bloque pas les autres.

## 10. Intégrer le travail des autres

1. PR reçue : vérifier qu'aucun fichier hors de leurs 2 modules n'est modifié, que
   `verify` est vert sur leurs modules et que la « note d'intégration » est présente.
2. Récupérer `develop`, lancer `verify` complet, puis ajouter **toi-même** dans un commit
   séparé : routes `api-gateway.yml`, fichiers `ticketflow-config`, blocs
   `infra/docker-compose.yml`, README racine.
3. Merge (squash), push `develop`, prévenir l'équipe.
4. Vérifier juste après le merge : gateway + les 2 services, un appel réel, un test.
5. Si la PR touche un fichier partagé : retire ces changements, applique-les toi-même.
6. `develop → main` uniquement en fin de sprint, avec tag `v0.x`.

```powershell
git checkout develop
git pull --ff-only
.\mvnw.cmd -B -ntp verify
git push origin develop
```

Si `develop` casse après un merge, on corrige sur `develop` (ne jamais bloquer les
branches des autres) et le propriétaire du module ouvre la PR de correction.
