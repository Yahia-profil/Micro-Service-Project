# Karim Mekouar — ticket-service + checkin-service

Branche : `feature/ticket-checkin` · Ports : 8086 (ticket), 8087 (checkin) ·
Rôle en plus : tests de contrat + tests de concurrence.
Binôme de secours : Yahia.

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
Packages : com.ticketflow.<nomduservice> sans tiret (ex. com.ticketflow.ticketservice).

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
Je suis Karim Mekouar. Je dois livrer ticket-service et checkin-service, plus les tests de
contrat et le test de concurrence.

TRAVAIL DÉTAILLÉ :
A. ticket-service (port 8086), package com.ticketflow.ticketservice
- Consomme ticketflow.booking.confirmed et crée un seul billet par réservation (bookingId unique).
- Entité Ticket : bookingId unique, eventId, customerId, code, qrPayload, issuedAt.
- qrPayload = données + signature HMAC (secret lu en configuration, jamais dans Git) ;
  contient bookingId, eventId, ticketCode, issuedAt.
- GET /api/tickets/{bookingId}, GET /api/tickets/code/{code}. Publie ticketflow.ticket.issued.
- Un événement rejoué ne crée pas de doublon.
B. checkin-service (port 8087), package com.ticketflow.checkinservice
- POST /api/checkins {qrPayload} : vérifie la signature EN LOCAL (aucun appel à ticket-service
  au runtime) et marque le billet utilisé.
  400 signature invalide, 404 billet inconnu, 409 billet déjà scanné.
- Entité Checkin : ticketCode unique, eventId, checkedInAt. GET /api/checkins?eventId=.
- Publie ticketflow.ticket.checked-in.
C. Transverse : un test de contrat par service consommé, et le test de concurrence de
   event-service (20 threads, capacité 5, exactement 5 succès, zéro survente).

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
   contracts/, infra/, .github/.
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
11. checkin-service ne doit jamais appeler ticket-service au runtime : vérification HMAC locale.

=== CE QUE J'ATTENDS DE TOI (IA) ===
- Réponds en français, code et identifiants en anglais.
- Ne propose que des changements dans le périmètre ci-dessus ; pour un changement de contrat,
  décris-le et arrête-toi (validation par l'intégrateur).
- Respecte ports, packages, endpoints et topics.
- Pour chaque fonctionnalité, fournis le code ET les tests.
- Si ma demande contredit une règle, dis-le et propose l'alternative conforme.
```

## 1. Mission

Après une réservation confirmée, quelqu'un doit pouvoir entrer à l'événement.
Tu livres l'émission du billet (code + QR signé) et le contrôle à l'entrée.
Les deux services partagent le même format de billet, mais `checkin` ne doit
**jamais** appeler `ticket` au runtime : il vérifie la signature localement.

## 2. Setup sur ta machine (jour 1)

Prérequis : Windows, JDK 21, Git, IntelliJ IDEA.

```powershell
java -version      # 21.x
git --version
```

```powershell
git clone https://github.com/Yahia-profil/Micro-Service-Project.git
cd ticketflow
git checkout develop                 # si absente : git checkout -b develop origin/feature/step-08-resilience
git checkout -b feature/ticket-checkin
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

Vérifier : <http://localhost:8761> (Eureka) et `Invoke-RestMethod http://localhost:8083/api/bookings`.

Compiler tes modules (Yahia pousse le squelette vide) :

```powershell
.\mvnw.cmd -B -ntp -pl services/ticket-service,services/checkin-service -am verify
```

Si le squelette n'existe pas encore, copie `services/booking-service` et change
`artifactId`, package, port. Kafka sera ajouté par Yahia : en attendant, travaille en
mode « lecture de message simulé » (service + endpoint de test).

## 3. ticket-service (port 8086)

But : émettre un billet par réservation confirmée, une seule fois.

| Méthode | URL | Rôle |
|---|---|---|
| GET | `/api/tickets/{bookingId}` | billet d'une réservation |
| GET | `/api/tickets/code/{code}` | retrouver par code |

- Consomme `ticketflow.booking.confirmed`.
- Table `tickets` : `bookingId` unique, `eventId`, `customerId`, `code`, `qrPayload`,
  `issuedAt`.
- Le `qrPayload` est signé (HMAC avec un secret fourni par la config). Il contient
  `bookingId`, `eventId`, `ticketCode`, `issuedAt`, et la signature.
- Un événement rejoué ne crée pas un second billet (unicité `bookingId`).
- Publie `ticketflow.ticket.issued`.

Étapes :
1. Module + entité + repo.
2. Service d'émission + signature HMAC.
3. Consommateur Kafka idempotent.
4. Contrôleur de lecture + tests (émission, rejeu, inconnu).

Optionnel : export PDF, envoi par `notification-service`.

## 4. checkin-service (port 8087)

But : valider un billet à l'entrée, sans dépendre de `ticket-service`.

| Méthode | URL | Rôle |
|---|---|---|
| POST | `/api/checkins` | valider un billet |
| GET | `/api/checkins?eventId=` | entrées d'un événement |

```json
{ "qrPayload": "<chaîne signée>" }
```

- Vérifie la signature **en local** avec le même secret HMAC.
- Signature invalide → `400`. Billet inconnu → `404`. Déjà scanné → `409`.
- Un même billet ne peut être validé qu'une fois, même en cas de double clic
  (clé d'idempotence ou contrainte unique sur `ticketCode`).
- Publie `ticketflow.ticket.checked-in` (utile pour le reporting).

Étapes :
1. Module + entité `Checkin` (code unique, `checkedInAt`).
2. Vérification HMAC (même code que `ticket`, dans un petit module partagé ou copié).
3. Contrôleur + tests (valide, signature invalide, double scan).

Optionnel : statistiques de remplissage, mode hors ligne.

## 5. Rôle transverse : tests de contrat et concurrence

- Après chaque service livré par un autre, ajouter un test qui vérifie que le JSON
  attendu correspond au contrat (`contracts/openapi`).
- Écrire le test de concurrence `event-service` : 20 threads, capacité 5 → exactement
  5 succès, zéro survente. C'est un critère du cahier des charges.

## 6. Optionnel / bonus

- QR réel (ZXing) au lieu d'une chaîne signée.
- Endpoint de révocation d'un billet.
- Export des entrées pour l'organisateur.

## 7. Règles minimales

- Tu ne modifies que `services/ticket-service` et `services/checkin-service` (+ leurs
  README). Pour la config, `application-local.yml` ; Yahia ajoute la config définitive.
- Ne touche pas : `pom.xml` racine, `contracts/`, `infra/`, `api-gateway`, les services
  des autres.
- Branche → PR vers `develop`, rebase avant push, un commit = un service.
- DoD : démarre seul, endpoints testés, erreurs testées, README, démo en 1 commande.

## 8. Démo de fin

```powershell
# 1. créer et confirmer une réservation sur booking (8083), puis :
Invoke-RestMethod http://localhost:8086/api/tickets/1
# 2. scanner le billet
Invoke-RestMethod -Method Post http://localhost:8087/api/checkins -ContentType application/json `
  -Body '{"qrPayload":"<copier le qrPayload du billet>"}'
# 3. rescanner : doit renvoyer 409
```

## 9. Si tu bloques

- Format du billet ou secret HMAC : toi (c'est ton contrat), préviens Yahia pour la config.
- Kafka : Yahia l'ajoute ; en attendant, teste ton service avec un endpoint qui simule
  l'événement `ticketflow.booking.confirmed`.

## 10. Intégrer ton travail

Quand tes 2 services sont prêts et testés :

```powershell
git fetch origin
git rebase origin/develop
.\mvnw.cmd -B -ntp -pl services/ticket-service,services/checkin-service -am verify
git push --force-with-lease
```

1. Ouvre une PR `feature/ticket-checkin` → **`develop`** (jamais vers `main`).
2. Joins une « note d'intégration » à la PR : route gateway (`/api/tickets/**`,
   `/api/checkins/**`), clé de config du secret HMAC, topics consommés
   (`ticketflow.booking.confirmed`) et produits (`ticketflow.ticket.issued`, `ticketflow.ticket.checked-in`),
   bloc Compose, commande de démo.
3. Yahia relit, ajoute les fichiers partagés (gateway, `ticketflow-config`, Compose),
   puis merge. Tu ne modifies jamais ces fichiers toi-même.
4. Après le merge, repars de `develop` :

```powershell
git checkout develop
git pull --ff-only
git branch -d feature/ticket-checkin
```

5. Si `develop` casse après ton merge, ouvre une PR de correction. On ne revert jamais
   le travail des autres.
