# checkin-service

Port **8087** · package `com.ticketflow.checkinservice` · H2 fichier (persistant) · client Eureka + Config · Kafka.
Contrôle les billets à l'entrée : vérifie le `qrPayload` signé par ticket-service, **refuse les billets révoqués** et
**n'admet chaque billet qu'une fois**.

| Méthode | Chemin | Rôle | Réponses |
|---|---|---|---|
| POST | `/api/checkins` | **profil `local` uniquement** : scan d'un billet `{"qrPayload": "..."}` (+ `eventId`, `gate` optionnels) | 201 admis, 400, 409 déjà utilisé ou révoqué, 422 mauvais événement |
| GET | `/api/checkins?eventId=` | **profil `local` uniquement** : entrées d'un événement, la plus ancienne d'abord | 200 (liste, éventuellement vide), 400 |
| GET | `/api/checkins/{ticketCode}` | **profil `local` uniquement** : entrée enregistrée pour ce billet | 200, 404 |
| POST | `/dev/booking-cancelled` | **profil `local` uniquement** : simule un message `ticketflow.booking.cancelled` (même JSON) | 200, 400 |

Hors profil `local`, **aucune route HTTP métier n'existe** (404) : voir [Contrôle des accès](#contrôle-des-accès).

Erreurs au format RFC 9457 (`application/problem+json`). Chaque refus de scan porte un champ **`reason`** que le
scanner peut afficher :

| `reason` | HTTP | Cas |
|---|---|---|
| `INVALID_TICKET` | 400 | signature fausse, autre clé, QR illisible ou format inconnu (message volontairement vague) |
| `TICKET_REVOKED` | 409 | billet authentique mais réservation **annulée** (avant ou après l'émission du billet) |
| `ALREADY_CHECKED_IN` | 409 | billet déjà passé ; la réponse donne `checkedInAt` et `gate` du premier passage |
| `WRONG_EVENT` | 422 | seulement si la porte envoie `eventId` : billet authentique mais pour un autre événement (il reste utilisable à la bonne porte) |

Une requête mal formée (`qrPayload` absent ou vide, `eventId` ≤ 0) donne aussi 400, sans `reason`.

`404 billet inconnu` (fiche) : la vérification étant locale, un QR correctement signé correspond forcément à un billet
émis ; un QR inconnu est donc un QR invalide (400). Le 404 s'applique à `GET /api/checkins/{ticketCode}`.

## Persistance
- Base **H2 fichier** : `$TICKETFLOW_DATA_DIR/checkin-service.mv.db` (défaut `./data`, relatif au répertoire de lancement ;
  `data/` est ignoré par Git). L'image Docker fixe `TICKETFLOW_DATA_DIR=/data` : **monter un volume sur `/data`**.
- Conservé au redémarrage : les entrées (un billet déjà scanné reste refusé en 409 avec l'heure et la porte du
  premier scan), les réservations révoquées (y compris au-delà de la rétention du topic) et les messages de l'outbox pas
  encore acquittés.
- Une base par instance (un fichier H2 = un seul processus). Schéma créé et complété par Hibernate
  (`ddl-auto=update`), jamais supprimé ; une évolution incompatible du schéma demanderait une migration.
- Les tests restent en H2 mémoire (`src/test/resources/application.properties`) ; `RestartTest` démarre le service
  deux fois sur un fichier H2 temporaire. Scénario complet sur un vrai broker : `infra/restart-scenario.sh`.

## Vérification
- **Locale, sans appel à ticket-service** : copie de `signing/TicketSigner` (contrat `TF1`, voir le README de
  ticket-service), HMAC-SHA256, comparaison à temps constant. Les portes fonctionnent même si ticket-service est tombé.
- Ordre : signature → révocation → événement (si fourni) → premier passage.
- **Un seul passage** : contrainte unique sur `ticket_code`. Le même QR scanné à plusieurs portes au même instant
  (capture d'écran partagée) n'admet qu'une personne (`CheckInConcurrencyTest`, 10 threads) ; les autres reçoivent 409.
- Aucune donnée personnelle : le QR ne contient pas le client, checkin-service ne le connaît pas.

## Révocation
- checkin-service consomme `ticketflow.booking.cancelled` et enregistre le `bookingId`
  annulé (`revoked_bookings`, une ligne par réservation, rejeu sans effet).
- Le `bookingId` est **signé dans le QR** : un billet est refusé que l'annulation soit arrivée avant ou après son
  émission, sans rien demander à ticket-service et sans nouveau topic.
- Le payload du message est ignoré : seule l'enveloppe compte (`eventType` `BookingCancelled` v1, `bookingId`).
- **Chaque instance connaît toutes les annulations** : un billet peut être scanné à n'importe quelle porte, donc
  chaque instance a son propre groupe de consommateurs, `checkin-service-revocations-${TICKETFLOW_INSTANCE_ID}`, et
  lit toutes les partitions. Un groupe partagé répartirait les annulations entre les instances.
  `TICKETFLOW_INSTANCE_ID` (défaut `1`) doit être **différent pour chaque instance et stable au redémarrage**, comme
  sa base.
- **Redémarrage** : la liste est persistante. À chaque attribution de partition, le listener **relit aussi le topic
  depuis le début** (rejeu sans effet), ce qui reconstruit une base perdue ou réinitialisée. Tant que la fin de chaque
  partition n'est pas atteinte, **la porte reste fermée** : `POST /api/checkins` répond `503`
  (`reason` = `REVOCATIONS_NOT_READY`, `Retry-After: 5`).
- **Kafka indisponible après le démarrage** : la fraîcheur de la liste est reconfirmée en continu (« position = fin
  du topic » sur chaque événement « idle » du conteneur, toutes les `spring.kafka.listener.idle-event-interval` = 1 s,
  et pendant un flux continu de messages). Si elle n'a pas pu être confirmée depuis
  `ticketflow.revocations.max-staleness` (15 s), parce que le broker est injoignable ou le consommateur en retard,
  la porte se **referme (503)**, puis se **rouvre** dès la confirmation suivante, une fois le retard rattrapé. Les
  entrées admises avant la panne restent valides.
- `ticketflow.revocations.require-catch-up=false` ouvre la porte sans aucune vérification (jour d'événement avec le
  broker en panne : les dernières annulations sont alors ignorées).
- Fenêtre inévitable : un billet scanné avant que l'annulation ait été consommée (délai normal de livraison Kafka,
  ou panne depuis moins de `max-staleness`) est admis ; l'entrée reste enregistrée.

## Kafka

| Sens | Topic | `eventType` | Clé |
|---|---|---|---|
| consomme (groupe propre à l'instance) | `ticketflow.booking.cancelled` | `BookingCancelled` v1 | `bookingId` |
| produit (via outbox) | `ticketflow.ticket.checked-in` | `TicketCheckedIn` v1 | `bookingId` |

Enveloppe commune (`contracts/events/envelope.schema.json`), payload : `eventId` (l'événement), `ticketCode`, `gate`,
`checkedInAt`. `ticketflow.events.publisher=log` remplace Kafka par un log (tests).

## Publication fiable (outbox)
Même mécanisme que ticket-service (copie du package `outbox`, pas de module partagé) : le message `TicketCheckedIn`
est écrit dans `outbox_events` **dans la même transaction que l'entrée**, puis `OutboxRelay` l'envoie et **attend
l'accusé Kafka** avant de le marquer publié. En cas d'échec il réessaie au tour suivant avec **le même JSON, donc le
même `eventId`**, sans laisser un message plus récent le doubler (`OutboxRelayTest` : panne puis reprise).
Livraison au moins une fois : les consommateurs dédupliquent sur `eventId`.

## Contrôle des accès
Rien ne vérifie aujourd'hui que l'appelant de `POST /api/checkins` est un **agent de contrôle**, ni que celui qui
liste les entrées est du personnel. Ces routes n'existent donc **qu'avec le profil `local`** (démo sur un poste) ;
`AccessDisabledTest` vérifie qu'elles répondent 404 sans lui. **Ne pas activer le profil `local` derrière la Gateway.**

Conditions pour les exposer via la Gateway (route `/api/checkins/**`) :
1. **Authentification à la Gateway** (JWT validé) ; les requêtes anonymes sont refusées avant le service.
2. **Identité vérifiable côté service** : le service valide lui-même le JWT relayé (resource server), ou la Gateway
   supprime tout en-tête d'identité venant du client puis injecte le sien, et le service n'accepte que les appels
   de la Gateway.
3. **Rôle vérifié côté serveur** : `POST /api/checkins` exige `GATE_AGENT` (sinon 403) ; la porte (`gate`) et, si
   possible, l'événement viennent du jeton de l'agent et non du corps de la requête.
4. `GET /api/checkins**` exige `ORGANIZER` ou `ADMIN`.
5. `/dev/**` n'est jamais routé ; le profil `local` n'est jamais actif en dehors d'un poste de développement.
6. Tests MockMvc : 401 sans jeton, 403 pour un client, 201 pour un agent.

Tant que 2 à 4 ne sont pas codés et testés, garder `@Profile("local")` sur `CheckInController`.

## Copie du signataire
`signing/TicketSigner` est une copie de celui de ticket-service (seul le package diffère). Un **vecteur de test commun**
(`GOLDEN_QR`, calculé avec openssl, indépendamment de Java) est vérifié dans les `TicketSignerTest` **des deux
services** : si l'une des copies dérive, un des deux builds casse.

## Secret HMAC
Même clé que ticket-service : `ticketflow.ticket.hmac-secret`, alimentée par **`TICKET_HMAC_SECRET`** (≥ 32 caractères),
**valeur identique** aux deux services, sinon tous les billets sont refusés. Jamais dans Git ; le service refuse de
démarrer sans elle. En local : copier `src/main/resources/application-local.yml.example` vers `application-local.yml`
(ignoré par Git).

## Lancer / démo (profil `local`)
```powershell
# Config Server et Kafka démarrés ; même secret pour les deux services
$env:TICKET_HMAC_SECRET="demo-secret-for-local-run-only-0123456789abcdef"
.\mvnw.cmd -pl services/ticket-service spring-boot:run "-Dspring-boot.run.profiles=local"    # 8086
.\mvnw.cmd -pl services/checkin-service spring-boot:run "-Dspring-boot.run.profiles=local"   # 8087

$msg = '{"eventId":"3f0c2a52-6d1e-4a1f-9b7c-2f5a1e8d4c10","eventType":"BookingConfirmed","eventVersion":1,' +
       '"occurredAt":"2026-11-15T12:00:00Z","bookingId":1,"payload":{"eventId":7,"customerId":42}}'
$t = Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg
$scan = @{ qrPayload = $t.qrPayload } | ConvertTo-Json
Invoke-RestMethod -Method Post http://localhost:8087/api/checkins -ContentType application/json -Body $scan  # 201
Invoke-RestMethod -Method Post http://localhost:8087/api/checkins -ContentType application/json -Body $scan  # 409 ALREADY_CHECKED_IN
Invoke-RestMethod "http://localhost:8087/api/checkins?eventId=7"

# Révocation : un second billet, puis l'annulation de sa réservation
$msg2 = $msg.Replace('"bookingId":1', '"bookingId":2').Replace('2f5a1e8d4c10', '2f5a1e8d4c11')
$t2 = Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg2
$cancel = '{"eventId":"9b1d4e63-7f2a-4b5c-8d9e-0a1b2c3d4e5f","eventType":"BookingCancelled","eventVersion":1,' +
          '"occurredAt":"2026-11-16T09:00:00Z","bookingId":2,"payload":{}}'
Invoke-RestMethod -Method Post http://localhost:8087/dev/booking-cancelled -ContentType application/json -Body $cancel
Invoke-RestMethod -Method Post http://localhost:8087/api/checkins -ContentType application/json `
  -Body (@{ qrPayload = $t2.qrPayload } | ConvertTo-Json)                                                  # 409 TICKET_REVOKED
```
Avec Kafka, publier le même message `BookingCancelled` sur `ticketflow.booking.cancelled` suffit : les deux services
le consomment.

## Tests
`.\mvnw.cmd -B -ntp -pl services/checkin-service -am verify` (41 tests, sans broker) : signature (vecteur commun,
falsification, autre clé, formats invalides, secret absent), API de démo (admission + message en outbox, QR seul,
second scan, billet falsifié, mauvais événement, requête invalide, liste par événement, consultation, **QR valide
refusé après annulation**, annulation reçue avant l'émission, annulation d'une autre réservation), routes absentes
hors profil `local`, consommateur `BookingCancelled` (contrat du message complet, rejeu, messages ignorés, relecture
depuis le début au démarrage), fraîcheur des révocations (porte fermée pendant le rattrapage, **Kafka qui tombe après
un premier scan réussi : 503 puis réouverture**, consommateur en retard, rééquilibrage), 503 avant rattrapage, contrat de l'enveloppe `TicketCheckedIn`, outbox (panne broker puis reprise avec le
même `eventId`), envoi Kafka (accusé, refus, absence d'accusé), câblage Kafka par défaut, scans simultanés,
**redémarrage** sur la même base (second scan toujours 409, billet révoqué toujours refusé, message en attente publié
ensuite avec le même `eventId`).
