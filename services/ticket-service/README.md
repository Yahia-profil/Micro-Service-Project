# ticket-service

Port **8086** · package `com.ticketflow.ticketservice` · H2 fichier (persistant) · client Eureka + Config · Kafka.
Émet **un seul billet signé par réservation confirmée** et le **révoque** si la réservation est annulée.

| Méthode | Chemin | Rôle | Réponses |
|---|---|---|---|
| GET | `/api/tickets/{bookingId}` | **profil `local` uniquement** : billet d'une réservation | 200, 404 |
| GET | `/api/tickets/code/{code}` | **profil `local` uniquement** : retrouver un billet par son code | 200, 404 |
| POST | `/dev/booking-confirmed` | **profil `local` uniquement** : simule un message `ticketflow.booking.confirmed` (même JSON) | 201 créé, 200 rejeu, 409 conflit ou réservation annulée, 400 |
| POST | `/dev/booking-cancelled` | **profil `local` uniquement** : simule un message `ticketflow.booking.cancelled` (même JSON) | 200, 400 |

Hors profil `local`, **aucune route HTTP métier n'existe** (404) : le service travaille uniquement par Kafka.
Voir [Contrôle des accès](#contrôle-des-accès). Erreurs au format RFC 9457 (`application/problem+json`).

Réponse d'un billet : `bookingId`, `eventId`, `customerId`, `code`, `status` (`VALID` | `REVOKED`), `qrPayload`
(**`null` si révoqué**), `issuedAt`, `revokedAt`.

## Persistance
- Base **H2 fichier** : `$TICKETFLOW_DATA_DIR/ticket-service.mv.db` (défaut `./data`, relatif au répertoire de lancement ;
  `data/` est ignoré par Git). L'image Docker fixe `TICKETFLOW_DATA_DIR=/data` : **monter un volume sur `/data`**.
- Conservé au redémarrage : les billets (même code, même QR), les révocations, les annulations reçues avant
  l'émission et les messages de l'outbox pas encore acquittés par Kafka (publiés au redémarrage, même `eventId`).
- Une base par instance (un fichier H2 = un seul processus). Schéma créé et complété par Hibernate
  (`ddl-auto=update`), jamais supprimé ; une évolution incompatible du schéma demanderait une migration.
- Les tests restent en H2 mémoire (`src/test/resources/application.properties`) ; `RestartTest` démarre le service
  deux fois sur un fichier H2 temporaire. Scénario complet sur un vrai broker : `infra/restart-scenario.sh`.

## Kafka

| Sens | Topic | `eventType` | Clé |
|---|---|---|---|
| consomme (groupe `ticket-service`) | `ticketflow.booking.confirmed` | `BookingConfirmed` v1 | `bookingId` |
| consomme (groupe `ticket-service`) | `ticketflow.booking.cancelled` | `BookingCancelled` v1 | `bookingId` |
| produit (via outbox) | `ticketflow.ticket.issued` | `TicketIssued` v1 | `bookingId` |

Messages JSON dans l'enveloppe commune (`contracts/events/envelope.schema.json`) :

```json
{ "eventId": "<uuid du message>", "eventType": "BookingConfirmed", "eventVersion": 1,
  "occurredAt": "2026-11-15T12:00:00Z", "bookingId": 1,
  "payload": { "eventId": 7, "customerId": 42 } }
```

- Payload `BookingConfirmed` **proposé** (pas encore de schéma dans `contracts/events/`) : `eventId` (l'événement,
  à ne pas confondre avec l'`eventId` UUID de l'enveloppe) et `customerId`. Les champs inconnus sont ignorés.
- `BookingCancelled` : seule l'**enveloppe** est lue (`bookingId`) ; le payload est ignoré, quel qu'il soit.
- Payload `TicketIssued` : `eventId`, `customerId`, `ticketCode`, `issuedAt`. Le `qrPayload` n'est **pas** diffusé.
- Message impossible à traiter (JSON illisible, champ manquant, autre `eventType`/version, même `bookingId` avec un
  autre événement/client, réservation déjà annulée) : journalisé puis **ignoré**, pour ne pas bloquer la partition.
  Toute autre erreur (base indisponible...) est relancée : retry borné du gestionnaire d'erreurs par défaut de Spring Kafka.
- `ticketflow.events.publisher=log` remplace l'envoi Kafka par un log (utilisé par les tests).

## Émission
- `BookingConfirmedListener` → `TicketIssuer.issue(event)` ; `/dev/booking-confirmed` appelle la même méthode
  (hors `/api/**`, jamais exposé par la Gateway).
- **Idempotence** : contrainte unique sur `booking_id`. Rejeu (même message ou même réservation republiée) → billet
  existant, rien n'est réécrit ; même `bookingId` avec un autre `eventId`/`customerId` → conflit. Deux livraisons
  simultanées → un seul billet (`TicketIssuerConcurrencyTest`, 10 threads).
- Code : `TKT-XXXX-XXXX-XXXX`, 60 bits de `SecureRandom` (alphabet Crockford) : non prédictible, sans donnée personnelle.

## Révocation
- `BookingCancelledListener` → `TicketRevoker.cancel(event)` : l'annulation est **enregistrée**
  (`booking_cancellations`, une ligne par `bookingId`), **même s'il n'existe pas encore de billet**, puis le billet
  éventuel passe à `REVOKED` (`revokedAt`). Rejeu sans effet.
- Les deux topics ne sont pas ordonnés entre eux : l'annulation peut être lue **avant** la confirmation. Dans ce cas
  la confirmation n'émet **aucun billet** (listener : message ignoré ; simulation : 409).
- Confirmation et annulation traitées **au même instant** : chaque côté valide sa propre ligne puis cherche celle de
  l'autre (l'émetteur relit les annulations **après** son commit). L'un des deux voit forcément l'autre : jamais de
  billet valide pour une réservation annulée (`CancellationRaceTest`, 40 courses ; le test échoue si l'on retire la
  relecture après commit).
- **L'entrée** : checkin-service consomme lui aussi `ticketflow.booking.cancelled` et refuse le QR (le `bookingId` est
  signé dans le QR). Il n'appelle jamais ticket-service. Voir son README.

## Publication fiable (outbox)
- Le message `TicketIssued` est écrit dans `outbox_events` **dans la même transaction que le billet** : il existe si
  et seulement si le billet existe. Son JSON (donc son `eventId`) est figé à ce moment.
- `OutboxRelay` (toutes les `ticketflow.outbox.poll-interval-ms`, 1 s) envoie les messages en attente, du plus ancien
  au plus récent, et **attend l'accusé Kafka** (`acks=all`, idempotence producteur, délai
  `ticketflow.outbox.ack-timeout-ms`) avant de marquer la ligne `published_at`.
- Échec (broker absent, timeout, refus) : la ligne reste en attente (`attempts`, `lastError`), le tour s'arrête là
  (un message plus récent ne double pas un message en échec), et le tour suivant **renvoie le même JSON, même
  `eventId`**, jusqu'à l'accusé (`OutboxRelayTest` : panne puis reprise).
- Livraison **au moins une fois** : un crash entre l'accusé et la mise à jour renvoie le message ; les consommateurs
  dédupliquent sur `eventId`.
- Limites : un message rejeté définitivement par le broker (ex. trop gros) bloque la file jusqu'à intervention (visible
  dans `lastError`) ; les lignes publiées ne sont pas encore purgées.

## Contrôle des accès
`GET /api/tickets/**` renvoie un `qrPayload` **utilisable** (il ouvre la porte) à qui le demande, sans vérifier que
l'appelant possède le billet. Ces routes n'existent donc **qu'avec le profil `local`** (démo sur un poste) et
`SimulationDisabledTest` vérifie qu'elles répondent 404 sans lui. **Ne pas activer le profil `local` derrière la
Gateway.**

Conditions pour les exposer via la Gateway (route `/api/tickets/**`) :
1. **Authentification à la Gateway** (JWT validé) ; les requêtes anonymes sont refusées avant le service.
2. **Identité vérifiable côté service** : le service valide lui-même le JWT relayé (resource server), ou la Gateway
   supprime tout en-tête d'identité venant du client puis injecte le sien, et le service n'accepte que les appels
   de la Gateway. Un en-tête `X-User-Id` posé par le client ne doit jamais suffire.
3. **Propriété vérifiée côté serveur** : `GET /api/tickets/{bookingId}` ne renvoie le billet que si
   `ticket.customerId` = client authentifié (sinon **404**, pour ne pas révéler l'existence du billet) ; rôle
   `ADMIN`/support en lecture **sans** `qrPayload`.
4. `GET /api/tickets/code/{code}` réservé au personnel (`STAFF`/`ADMIN`), **sans** `qrPayload` dans la réponse.
5. `/dev/**` n'est jamais routé ; le profil `local` n'est jamais actif en dehors d'un poste de développement.
6. Tests MockMvc : 401 sans jeton, 404 pour le billet d'un autre client, 200 pour le propriétaire.

Tant que 2 à 4 ne sont pas codés et testés, garder `@Profile("local")` sur `TicketController`.

## Contrat du `qrPayload` (partagé avec checkin-service)

```
TF1.<base64url(bookingId|eventId|ticketCode|issuedAt)>.<base64url(HMAC-SHA256(secret, "TF1." + partie 2))>
```
- base64url sans padding ; `issuedAt` en ISO-8601 UTC (millisecondes), ex. `42|7|TKT-7KQ2-M9XD-4HPA|2026-11-15T12:00:00.123Z`.
- Aucune donnée personnelle (pas de `customerId`).
- checkin-service vérifie **localement** avec une copie de `signing/TicketSigner` et **le même secret**
  (comparaison à temps constant).

## Secret HMAC
Clé `ticketflow.ticket.hmac-secret`, alimentée par la variable **`TICKET_HMAC_SECRET`** (≥ 32 caractères).
Jamais dans Git : le service **refuse de démarrer** sans elle. En local : copier
`src/main/resources/application-local.yml.example` vers `application-local.yml` (ignoré par Git via le
`.gitignore` du module). La valeur dans `src/test/resources` est une valeur de test factice.

## Lancer / démo (profil `local`)
```powershell
# Config Server (8888) et Kafka démarrés au préalable (docs/equipe/00-etat-du-projet.md, section 5)
$env:TICKET_HMAC_SECRET="demo-secret-for-local-run-only-0123456789abcdef"
.\mvnw.cmd -pl services/ticket-service spring-boot:run "-Dspring-boot.run.profiles=local"

$msg = '{"eventId":"3f0c2a52-6d1e-4a1f-9b7c-2f5a1e8d4c10","eventType":"BookingConfirmed","eventVersion":1,' +
       '"occurredAt":"2026-11-15T12:00:00Z","bookingId":1,"payload":{"eventId":7,"customerId":42}}'
Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg  # 201
Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg  # 200, même billet
Invoke-RestMethod http://localhost:8086/api/tickets/1                                                              # VALID

$cancel = '{"eventId":"9b1d4e63-7f2a-4b5c-8d9e-0a1b2c3d4e5f","eventType":"BookingCancelled","eventVersion":1,' +
          '"occurredAt":"2026-11-16T09:00:00Z","bookingId":1,"payload":{}}'
Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-cancelled -ContentType application/json -Body $cancel
Invoke-RestMethod http://localhost:8086/api/tickets/1                                                              # REVOKED, qrPayload null
```

Par Kafka (sans booking-service) :
```powershell
docker exec -i kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 `
  --topic ticketflow.booking.confirmed --property parse.key=true --property key.separator="|"
# puis coller : 2|{"eventId":"0b6f...","eventType":"BookingConfirmed","eventVersion":1,"occurredAt":"2026-11-15T12:00:00Z","bookingId":2,"payload":{"eventId":7,"customerId":42}}
```

## Tests
`.\mvnw.cmd -B -ntp -pl services/ticket-service -am verify` (38 tests, sans broker) : signature (vecteur commun
partagé avec checkin-service, aller-retour, contenu falsifié, autre clé, formats invalides, secret absent), codes,
API de démo (émission, lecture, rejeu, conflit, 404, message invalide, révocation, annulation reçue avant la
confirmation), routes absentes hors profil `local`, listeners Kafka (émission, redélivrance, annulation, messages
ignorés), contrats (messages `BookingConfirmed` et `BookingCancelled` complets acceptés, enveloppe `TicketIssued`),
livraisons concurrentes, course confirmation/annulation, outbox (panne broker puis reprise avec le même `eventId`,
ordre conservé), envoi Kafka (accusé, refus, absence d'accusé), câblage Kafka par défaut, **redémarrage** sur la
même base (billet, révocation, annulation anticipée et message en attente conservés, publié ensuite avec le même
`eventId`).
