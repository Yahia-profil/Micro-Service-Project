# Meriem El Bachir — ai-assistant-service + pricing-service

Branche : `feature/ai-pricing` · Ports : 8093 (ai-assistant), 8090 (pricing) ·
Rôle en plus : documentation / ADR.
Binôme de secours : Zoubaidi.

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
Packages : com.ticketflow.<nomduservice> sans tiret (ex. com.ticketflow.pricingservice).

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
Je suis Meriem El Bachir. Je dois livrer pricing-service et ai-assistant-service, plus les
ADR et le README racine.

TRAVAIL DÉTAILLÉ :
A. pricing-service (port 8090), package com.ticketflow.pricingservice
- POST /api/pricing/promos, GET /api/pricing/promos, POST /api/pricing/quote
  {eventId, quantity, unitPrice, promoCode?} -> {unitPrice, discount, total, promoApplied}.
- Entité PromoCode : code unique, percentage, validFrom, validTo, maxUses.
- Code inconnu ou expiré -> promoApplied=false, sans erreur. Publie ticketflow.promo.redeemed.
- Appelé par booking uniquement si promoCode est fourni ; si pricing est indisponible,
  booking continue sans remise. Seul l'intégrateur modifie booking.
B. ai-assistant-service (port 8093), package com.ticketflow.aiassistantservice
- POST /api/assistant/ask {question} -> {answer} ; POST /api/telegram/webhook optionnel.
- assistant.enabled=false par défaut.
- Outils en LECTURE SEULE : recherche d'événements (event-service) et statut de réservation
  (booking-service), avec timeout court.
- Interdits : confirmer, payer, annuler, modifier un profil. Un refus explicite est une
  réponse valide. Adaptateur LLM derrière une interface + mode stub sans clé.
- Aucune clé API dans Git ; panne Telegram/IA -> réponse d'indisponibilité, aucun impact achat.
C. Transverse
- Une ADR par décision ouverte (fournisseur IA, Telegram webhook/polling, données envoyées
  au modèle, version Angular) et le README racine (avec l'intégrateur).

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
11. L'assistant ne doit jamais écrire : uniquement des lectures (catalogue, statut de réservation).

=== CE QUE J'ATTENDS DE TOI (IA) ===
- Réponds en français, code et identifiants en anglais.
- Ne propose que des changements dans le périmètre ci-dessus ; pour un changement de contrat,
  décris-le et arrête-toi (validation par l'intégrateur).
- Respecte ports, packages, endpoints et topics.
- Pour chaque fonctionnalité, fournis le code ET les tests.
- Si ma demande contredit une règle, dis-le et propose l'alternative conforme.
```

## 1. Mission

Deux services qui enrichissent le parcours sans jamais le bloquer : un assistant
(Telegram + IA, en lecture seule) et un moteur de promotions. Si l'un des deux tombe,
la réservation doit continuer exactement comme avant.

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
git checkout -b feature/ai-pricing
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
.\mvnw.cmd -B -ntp -pl services/ai-assistant-service,services/pricing-service -am verify
```

## 3. pricing-service (port 8090)

But : gérer des codes promo et calculer un prix. Optionnel pour le parcours : appelé
seulement si la requête de réservation contient un `promoCode`.

| Méthode | URL | Rôle |
|---|---|---|
| POST | `/api/pricing/promos` | créer un code promo |
| GET | `/api/pricing/promos` | lister |
| POST | `/api/pricing/quote` | calculer un prix |

```json
// POST /api/pricing/quote
{ "eventId": 1, "quantity": 2, "unitPrice": 500.00, "promoCode": "EARLY10" }
// réponse
{ "unitPrice": 500.00, "discount": 100.00, "total": 900.00, "promoApplied": true }
```

- Table `promo_codes` : code unique, pourcentage, date de début/fin, usages max.
- Quote : applique la remise si le code est valide, sinon `promoApplied=false` sans erreur.
- Endpoint de création protégé par un simple en-tête admin pour le MVP.
- Publie `ticketflow.promo.redeemed` quand une remise est appliquée.
- Si `pricing` est indisponible, `booking` continue **sans remise** (fallback).

Étapes :
1. Module + entités + repo.
2. Service de calcul + validation des dates/limites.
3. Contrôleur + tests (code valide, expiré, inconnu, quantité 0).

Optionnel : règles par catégorie, remise fixe en euros, cumul interdit.

## 4. ai-assistant-service (port 8093)

But : répondre à des questions sur le catalogue et les réservations, **sans jamais
écrire** dans le système.

| Méthode | URL | Rôle |
|---|---|---|
| POST | `/api/assistant/ask` | question en texte, réponse en texte |
| POST | `/api/telegram/webhook` | webhook Telegram (optionnel) |

- Désactivé par défaut : `assistant.enabled=false`.
- Outils autorisés, en lecture seule : rechercher des événements (`event-service`),
  consulter le statut d'une réservation (`booking-service`).
- Interdits : confirmer, payer, annuler, modifier un profil. Un refus explicite est une
  réponse valide.
- Adaptateur IA isolé derrière une interface ; fournisseur choisi dans un ADR
  (`docs/adr/`). En attendant, un mode `stub` répond à partir des données réelles.
- Toute panne (Telegram, IA, service distant) → réponse d'indisponibilité, aucun impact
  sur la réservation.

Étapes :
1. Module + interface `LlmClient` + mode `stub`.
2. Outils de lecture (clients HTTP vers event/booking, timeouts courts).
3. Endpoint `/ask` + garde-fous (pas d'écriture, pas de secrets dans les logs).
4. Webhook Telegram optionnel + tests (question catalogue, réservation, refus).

Optionnel : Spring AI, historique de conversation, limitation de débit.

## 5. Rôle transverse : documentation / ADR

- Un ADR par décision ouverte : fournisseur IA, Telegram webhook/polling, données
  envoyées au modèle, version Angular.
- Tenir à jour le README racine (tableau des modules, ports, état).
- Vérifier que chaque service a un README correct (rôle, endpoints, config, tests).

## 6. Optionnel / bonus

- Réponses citées (lien vers l'événement source).
- Résumé du catalogue par ville/date.
- Mode « démo » sans clé IA (stub déterministe).

## 7. Règles minimales

- Tu ne modifies que `services/ai-assistant-service`, `services/pricing-service`,
  `docs/adr/` et le README racine **avec accord de Yahia**.
- Ne touche pas : `pom.xml` racine, `contracts/`, `infra/`, `api-gateway`, les services
  des autres.
- Aucune clé API dans Git : variables d'environnement ou `.env` ignoré.
- Branche → PR vers `develop`, rebase avant push, un commit = un service.

## 8. Démo de fin

```powershell
# promotion
Invoke-RestMethod -Method Post http://localhost:8090/api/pricing/quote -ContentType application/json `
  -Body '{"eventId":1,"quantity":2,"unitPrice":500.00,"promoCode":"EARLY10"}'
# assistant (mode stub)
Invoke-RestMethod -Method Post http://localhost:8093/api/assistant/ask -ContentType application/json `
  -Body '{"question":"Quels concerts à Alger ce mois-ci ?"}'
# assistant avec une demande interdite : doit refuser
-Body '{"question":"Annule ma réservation 12"}'
```

## 9. Si tu bloques

- Fournisseur IA / clé : reste en mode `stub` et avance ; l'ADR peut être écrit sans
  fournisseur choisi.
- Telegram : commence par `/api/assistant/ask`, le webhook est optionnel.

## 10. Intégrer ton travail

Quand tes 2 services sont prêts et testés :

```powershell
git fetch origin
git rebase origin/develop
.\mvnw.cmd -B -ntp -pl services/pricing-service,services/ai-assistant-service -am verify
git push --force-with-lease
```

1. Ouvre une PR `feature/ai-pricing` → **`develop`** (jamais vers `main`).
2. Joins une « note d'intégration » à la PR : routes gateway (`/api/pricing/**`,
   `/api/assistant/**`), ports 8090/8093, `assistant.enabled=false` par défaut, topic produit
   (`ticketflow.promo.redeemed`), variable d'environnement du jeton Telegram (jamais dans Git),
   bloc Compose, ADR ajoutées, commande de démo.
3. Yahia relit, ajoute les fichiers partagés (gateway, `ticketflow-config`, Compose, README
   racine), puis merge. Tu ne modifies jamais ces fichiers toi-même.
4. Après le merge, repars de `develop` :

```powershell
git checkout develop
git pull --ff-only
git branch -d feature/ai-pricing
```

5. Si `develop` casse après ton merge, ouvre une PR de correction. On ne revert jamais le
   travail des autres.
