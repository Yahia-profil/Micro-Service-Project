# Saki Ayman — notification-service + waitlist-service (+ lead frontend)

Branche : `feature/notification-waitlist` · Ports : 8085 (notification), 8089 (waitlist) ·
Rôle en plus : lead frontend (socle Angular, routing, déploiement).
Binôme de secours : Meriem.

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
Packages : com.ticketflow.<nomduservice> sans tiret (ex. com.ticketflow.notificationservice).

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
Je suis Saki Ayman. Je dois livrer notification-service, waitlist-service et le socle du
frontend Angular (le reste de l'équipe ajoute ensuite les pages de son domaine).

TRAVAIL DÉTAILLÉ :
A. notification-service (port 8085), package com.ticketflow.notificationservice
- Consomme ticketflow.booking.confirmed, ticketflow.payment.failed, ticketflow.booking.expired, ticketflow.waitlist.offer.
- Entité Notification : eventId unique (idempotence), recipient, channel, subject, body, sentAt.
- Adaptateur log par défaut (notification.channel=log), interface NotificationSender.
- GET /api/notifications?recipient=, GET /api/notifications/{id}. Aucun vrai envoi d'email.
B. waitlist-service (port 8089), package com.ticketflow.waitlistservice
- POST /api/waitlist {eventId, customerId}, GET /api/waitlist?eventId=, DELETE /api/waitlist/{id}.
- Entité WaitlistEntry : eventId, customerId, position, status
  WAITING|OFFERED|EXPIRED|CONVERTED. Un client ne s'inscrit pas deux fois au même événement.
- Consomme ticketflow.event.sold-out (active la file) et ticketflow.seat.released (offre au premier de la file).
  Publie ticketflow.waitlist.offer. Une offre expire et la place passe au suivant.
- Ne pas implémenter les producteurs ticketflow.event.sold-out / ticketflow.seat.released (c'est l'intégrateur).
C. Frontend Angular
- Appels uniquement via http://localhost:8080 (gateway), jamais par un port de service.
- Sprint 1 : shell + routing + client HTTP + une seule page catalogue + gestion des erreurs
  + build Docker. Ensuite, chacun ajoute les pages de son domaine et je review le socle commun.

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
11. Une panne de notification ne doit jamais annuler ni bloquer une réservation confirmée.

=== CE QUE J'ATTENDS DE TOI (IA) ===
- Réponds en français, code et identifiants en anglais.
- Ne propose que des changements dans le périmètre ci-dessus ; pour un changement de contrat,
  décris-le et arrête-toi (validation par l'intégrateur).
- Respecte ports, packages, endpoints et topics.
- Pour chaque fonctionnalité, fournis le code ET les tests.
- Si ma demande contredit une règle, dis-le et propose l'alternative conforme.
```

## 1. Mission

Deux services légers, tous les deux déclenchés par des événements de réservation :
prévenir le client (notification) et gérer la liste d'attente quand un événement est
complet (waitlist). Aucun des deux n'est sur le chemin critique : s'ils tombent, la
réservation reste valide.

Tu es aussi le lead du frontend : tu poses le socle Angular et chacun ajoute les pages
de ses services.

## 2. Setup sur ta machine (jour 1)

Prérequis : Windows, JDK 21, Git, IntelliJ IDEA, Node.js LTS (pour le front).

```powershell
java -version      # 21.x
node --version     # 20.x ou 22.x
git --version
```

```powershell
git clone https://github.com/Yahia-profil/Micro-Service-Project.git
cd ticketflow
git checkout develop                 # si absente : git checkout -b develop origin/feature/step-08-resilience
git checkout -b feature/notification-waitlist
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

Vérifier : <http://localhost:8761> et `Invoke-RestMethod http://localhost:8083/api/bookings`.

```powershell
.\mvnw.cmd -B -ntp -pl services/notification-service,services/waitlist-service -am verify
```

## 3. notification-service (port 8085)

But : envoyer une notification simulée pour chaque événement important.

| Méthode | URL | Rôle |
|---|---|---|
| GET | `/api/notifications?recipient=` | historique des notifications |
| GET | `/api/notifications/{id}` | détail |

- Consomme `ticketflow.booking.confirmed`, `ticketflow.payment.failed`, `ticketflow.booking.expired`,
  `ticketflow.waitlist.offer`.
- Table `notifications` : `eventId` (unique, idempotence), `recipient`, `channel`,
  `subject`, `body`, `sentAt`.
- Adaptateur par défaut : `log` (`notification.channel=log`). Aucun vrai envoi d'email
  dans le MVP.
- Un événement rejoué ne renvoie pas deux fois la même notification.

Étapes :
1. Module + entité + repo.
2. Consommateur Kafka idempotent + rendu du message.
3. Adaptateur `log` + interface `NotificationSender` (prête pour un futur email).
4. API de lecture + tests (confirmation, rejeu, refus de paiement).

Optionnel : templates par type, préférences client, vrai SMTP en local (MailHog).

## 4. waitlist-service (port 8089)

But : quand un événement est complet, proposer une place dès qu'elle se libère.

| Méthode | URL | Rôle |
|---|---|---|
| POST | `/api/waitlist` | s'inscrire (`eventId`, `customerId`) |
| GET | `/api/waitlist?eventId=` | file d'attente |
| DELETE | `/api/waitlist/{id}` | se retirer |

- Consomme `ticketflow.event.sold-out` (active la liste) et `ticketflow.seat.released`
  (propose la place au premier de la file).
- Table `waitlist_entries` : `eventId`, `customerId`, `position`, `status`
  (`WAITING | OFFERED | EXPIRED | CONVERTED`).
- Une offre a une durée limitée ; si elle expire, on passe au suivant.
- Publie `ticketflow.waitlist.offer` (consommé par `notification`).
- Idempotence : un client ne peut pas s'inscrire deux fois au même événement.

Étapes :
1. Module + entité + repo (ordre d'arrivée).
2. Endpoints d'inscription/consultation/retrait + validation.
3. Consommateur `seat.released` → offre au suivant.
4. Tests (inscription, doublon, offre, expiration).

Optionnel : priorité par ancienneté, promotion automatique de l'offre.

## 5. Rôle transverse : lead frontend

- Créer `frontend/` (Angular standalone, routing, thème simple, client HTTP vers
  `http://localhost:8080` — toujours le gateway, jamais les ports directs).
- **Sprint 1** : une seule page (catalogue) + gestion des erreurs + build Docker.
  C'est la tranche verticale qui prouve que toute la chaîne UI fonctionne.
- Ensuite, chaque personne ajoute les pages de ses services dans
  `frontend/src/app/<domaine>/` ; tu reviewes le socle commun.
- Ne pas démarrer l'UI complète tout de suite : incréments par sprint, polissage à la fin.

## 6. Optionnel / bonus

- WebSocket ou SSE pour les notifications en direct.
- Écran « file d'attente » avec position en temps réel.
- Accessibilité clavier et responsive.

## 7. Règles minimales

- Tu ne modifies que `services/notification-service`, `services/waitlist-service`,
  `frontend/src/app/<tes domaines>`, et les README associés.
- Ne touche pas : `pom.xml` racine, `contracts/`, `infra/`, `api-gateway`, les services
  des autres.
- Config locale dans `application-local.yml` ; Yahia ajoute la config définitive.
- Branche → PR vers `develop`, rebase avant push, un commit = un service.

## 8. Démo de fin

```powershell
# confirmer une réservation, puis :
Invoke-RestMethod "http://localhost:8085/api/notifications?recipient=99"
# s'inscrire en liste d'attente
Invoke-RestMethod -Method Post http://localhost:8089/api/waitlist -ContentType application/json `
  -Body '{"eventId":1,"customerId":99}'
Invoke-RestMethod "http://localhost:8089/api/waitlist?eventId=1"
# frontend
cd frontend; npm start
```

## 9. Si tu bloques

- Kafka : Yahia l'ajoute au Sprint 0 ; en attendant, teste avec un endpoint qui simule
  l'événement.
- Angular/CORS : vérifie d'abord que l'appel passe par `http://localhost:8080`, pas par
  le port du service.

## 10. Intégrer ton travail

Quand tes 2 services (et la tranche frontend) sont prêts et testés :

```powershell
git fetch origin
git rebase origin/develop
.\mvnw.cmd -B -ntp -pl services/notification-service,services/waitlist-service -am verify
git push --force-with-lease
```

1. Ouvre une PR `feature/notification-waitlist` → **`develop`** (jamais vers `main`).
2. Joins une « note d'intégration » à la PR : routes gateway (`/api/notifications/**`,
   `/api/waitlist/**`), ports 8085/8089, topics consommés (`ticketflow.booking.confirmed`,
   `ticketflow.payment.failed`, `ticketflow.booking.expired`, `ticketflow.event.sold-out`, `ticketflow.seat.released`),
   topic produit (`ticketflow.waitlist.offer`), bloc Compose, page Angular ajoutée, commande de démo.
3. Yahia relit, ajoute les fichiers partagés (gateway, `ticketflow-config`, Compose, README
   racine), puis merge. Tu ne modifies jamais ces fichiers toi-même.
4. Après le merge, repars de `develop` :

```powershell
git checkout develop
git pull --ff-only
git branch -d feature/notification-waitlist
```

5. Les autres développeurs ajoutent leurs pages dans `frontend/src/app/<domaine>/` via leur
   propre PR ; tu reviewes le socle commun, pas leur logique métier.
6. Si `develop` casse après ton merge, ouvre une PR de correction. On ne revert jamais le
   travail des autres.
