# Zoubaidi Yazid — invoice-service + reporting-service

Branche : `feature/invoice-reporting` · Ports : 8088 (invoice), 8091 (reporting) ·
Rôle en plus : Docker/Compose + scénarios de démonstration.
Binôme de secours : Saki.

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
Packages : com.ticketflow.<nomduservice> sans tiret (ex. com.ticketflow.invoiceservice).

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
Je suis Zoubaidi Yazid. Je dois livrer invoice-service et reporting-service, plus le Compose
et les scénarios de démonstration.

TRAVAIL DÉTAILLÉ :
A. invoice-service (port 8088), package com.ticketflow.invoiceservice
- Consomme ticketflow.payment.succeeded et crée une seule facture par paiement (paymentId unique).
- Entité Invoice : paymentId unique, bookingId, customerId, number (INV-AAAA-000123),
  amount, issuedAt.
- GET /api/invoices/{id}, GET /api/invoices?bookingId=, GET /api/invoices?customerId=.
- Rejeu idempotent. Aucun PDF obligatoire.
B. reporting-service (port 8091), package com.ticketflow.reportingservice
- Consomme les événements booking, payment, ticket et checkin ; agrège par jour.
- GET /api/reports/sales?from=&to= (nombre de réservations, revenus),
  GET /api/reports/occupancy?eventId= (places vendues / capacité).
- Compteurs idempotents (clé eventId) : après un rejeu de topic, les chiffres restent justes.
C. Transverse
- Maintenir infra/docker-compose.yml avec l'intégrateur (un bloc par service, healthchecks).
- Écrire docs/demo.md : nominal, refus de paiement, service coupé, rejeu.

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
   contracts/, infra/, .github/ (infra/docker-compose.yml se modifie avec l'intégrateur).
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
11. Une facture ne doit jamais être émise autrement que sur ticketflow.payment.succeeded.

=== CE QUE J'ATTENDS DE TOI (IA) ===
- Réponds en français, code et identifiants en anglais.
- Ne propose que des changements dans le périmètre ci-dessus ; pour un changement de contrat,
  décris-le et arrête-toi (validation par l'intégrateur).
- Respecte ports, packages, endpoints et topics.
- Pour chaque fonctionnalité, fournis le code ET les tests.
- Si ma demande contredit une règle, dis-le et propose l'alternative conforme.
```

## 1. Mission

Transformer les paiements en documents (factures) et les événements en chiffres
(nombre de réservations, revenus, remplissage). Les deux services sont en aval :
ils lisent Kafka, ils n'appellent jamais le parcours d'achat.

## 2. Setup sur ta machine (jour 1)

Prérequis : Windows, JDK 21, Git, IntelliJ IDEA, Docker Desktop.

```powershell
java -version      # 21.x
git --version
docker --version   # pour la suite (Compose)
```

```powershell
git clone https://github.com/Yahia-profil/Micro-Service-Project.git
cd ticketflow
git checkout develop                 # si absente : git checkout -b develop origin/feature/step-08-resilience
git checkout -b feature/invoice-reporting
```

Lancer la base (4 terminaux, dans cet ordre) :

```powershell
# Terminal 1
$env:CONFIG_GIT_URI="https://github.com/Yahia-profil/ticketflow-config.git"
.\mvnw.cmd -pl services/config-server spring-boot:run
```

```powershell
.\mvnw.cmd -pl services/discovery-server spring-boot:run
.\mvnw.cmd -pl services/event-service spring-boot:run
.\mvnw.cmd -pl services/booking-service spring-boot:run
```

Vérifier : <http://localhost:8761> et `Invoke-RestMethod http://localhost:8082/api/events`.

```powershell
.\mvnw.cmd -B -ntp -pl services/invoice-service,services/reporting-service -am verify
```

## 3. invoice-service (port 8088)

But : produire une facture pour chaque paiement approuvé, une seule fois.

| Méthode | URL | Rôle |
|---|---|---|
| GET | `/api/invoices/{id}` | facture |
| GET | `/api/invoices?bookingId=` | facture d'une réservation |
| GET | `/api/invoices?customerId=` | factures d'un client |

- Consomme `ticketflow.payment.succeeded`.
- Table `invoices` : `paymentId` unique (idempotence), `bookingId`, `customerId`,
  `number`, `amount`, `issuedAt`.
- Numérotation lisible : `INV-2026-000123`.
- Un événement rejoué ne crée pas de seconde facture.

Étapes :
1. Module + entité + repo.
2. Consommateur Kafka idempotent + génération du numéro.
3. Contrôleur de lecture + tests (création, rejeu, inconnu).

Optionnel : export PDF simple, mention TVA, envoi par `notification-service`.

## 4. reporting-service (port 8091)

But : répondre aux questions « combien on a vendu ? » et « quel est le remplissage ? ».

| Méthode | URL | Rôle |
|---|---|---|
| GET | `/api/reports/sales?from=&to=` | réservations et revenus sur une période |
| GET | `/api/reports/occupancy?eventId=` | places vendues / capacité |

- Consomme les événements de `booking`, `payment`, `ticket` et `checkin`.
- Table `daily_stats` (ou agrégats à la volée) : date, réservations, revenus, billets.
- Idempotence : un événement rejoué ne double pas les compteurs (clé = `eventId`).
- Les chiffres doivent rester justes après un rejeu de topic (test obligatoire).

Étapes :
1. Module + modèle d'agrégat + repo.
2. Consommateur idempotent.
3. Endpoints de rapport + tests (période, remplissage, rejeu).

Optionnel : export CSV, regroupement par ville/catégorie, cache court.

## 5. Rôle transverse : Docker/Compose et démos

- Maintenir `infra/docker-compose.yml` (avec Yahia) : un bloc par service, healthchecks.
- Écrire le scénario de démonstration complet (commandes + résultats attendus) dans
  `docs/demo.md` : nominal, refus de paiement, service coupé, rejeu.
- Vérifier régulièrement `docker compose up` depuis un clone propre.

## 6. Optionnel / bonus

- Facture PDF avec numéro de série.
- Tableau de bord HTML minimal servi par le frontend.
- Graphiques (ventes par jour) côté Angular.

## 7. Règles minimales

- Tu ne modifies que `services/invoice-service`, `services/reporting-service`, et
  `infra/docker-compose.yml` **avec accord de Yahia**.
- Ne touche pas : `pom.xml` racine, `contracts/`, `api-gateway`, les services des autres.
- Config locale dans `application-local.yml` ; Yahia ajoute la config définitive.
- Branche → PR vers `develop`, rebase avant push, un commit = un service.

## 8. Démo de fin

```powershell
# après un paiement approuvé :
Invoke-RestMethod "http://localhost:8088/api/invoices?bookingId=1"
Invoke-RestMethod "http://localhost:8091/api/reports/sales?from=2026-01-01&to=2026-12-31"
Invoke-RestMethod "http://localhost:8091/api/reports/occupancy?eventId=1"
```

## 9. Si tu bloques

- Kafka : Yahia l'ajoute au Sprint 0 ; en attendant, simule l'événement par un endpoint
  interne ou un test.
- Compose : si le réseau Docker te résiste, lance les services à la main et documente
  l'écart ; ne bloque pas les autres.

## 10. Intégrer ton travail

Quand tes 2 services sont prêts et testés :

```powershell
git fetch origin
git rebase origin/develop
.\mvnw.cmd -B -ntp -pl services/invoice-service,services/reporting-service -am verify
git push --force-with-lease
```

1. Ouvre une PR `feature/invoice-reporting` → **`develop`** (jamais vers `main`).
2. Joins une « note d'intégration » à la PR : routes gateway (`/api/invoices/**`,
   `/api/reports/**`), ports 8088/8091, topics consommés (`ticketflow.payment.succeeded`, événements
   booking/payment/ticket/checkin), blocs Compose + healthchecks, `docs/demo.md`, commande
   de démo.
3. Yahia relit, ajoute les fichiers partagés (gateway, `ticketflow-config`, Compose), puis
   merge. Les modifications de `infra/docker-compose.yml` sont appliquées par lui.
4. Après le merge, repars de `develop` :

```powershell
git checkout develop
git pull --ff-only
git branch -d feature/invoice-reporting
```

5. Si `develop` casse après ton merge, ouvre une PR de correction. On ne revert jamais le
   travail des autres.
