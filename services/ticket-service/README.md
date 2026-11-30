# ticket-service

Port **8086** · package `com.ticketflow.ticketservice` · H2 en mémoire · client Eureka + Config · Kafka.
Émet **un seul billet signé par réservation confirmée** et permet de le consulter.

| Méthode | Chemin | Rôle | Réponses |
|---|---|---|---|
| GET | `/api/tickets/{bookingId}` | billet d'une réservation | 200, 404 |
| GET | `/api/tickets/code/{code}` | retrouver un billet par son code | 200, 404 |
| POST | `/dev/booking-confirmed` | **profil `local` uniquement** : simule la réception d'un message `ticketflow.booking.confirmed` (même JSON) | 201 créé, 200 rejeu, 409 conflit, 400 |

Erreurs au format RFC 9457 (`application/problem+json`).

## Kafka

| Sens | Topic | `eventType` | Clé |
|---|---|---|---|
| consomme (groupe `ticket-service`) | `ticketflow.booking.confirmed` | `BookingConfirmed` v1 | `bookingId` |
| produit | `ticketflow.ticket.issued` | `TicketIssued` v1 | `bookingId` |

Messages JSON dans l'enveloppe commune (`contracts/events/envelope.schema.json`) :

```json
{ "eventId": "<uuid du message>", "eventType": "BookingConfirmed", "eventVersion": 1,
  "occurredAt": "2026-11-15T12:00:00Z", "bookingId": 1,
  "payload": { "eventId": 7, "customerId": 42 } }
```

- Payload `BookingConfirmed` **proposé** (pas encore de schéma dans `contracts/events/`) : `eventId` (l'événement,
  à ne pas confondre avec l'`eventId` UUID de l'enveloppe) et `customerId`. Les champs inconnus sont ignorés.
- Payload `TicketIssued` : `eventId`, `customerId`, `ticketCode`, `issuedAt`. Le `qrPayload` n'est **pas** diffusé.
- Message impossible à traiter (JSON illisible, champ manquant, autre `eventType`/version, même `bookingId` avec un
  autre événement/client) : journalisé puis **ignoré**, pour ne pas bloquer la partition. Toute autre erreur (base
  indisponible...) est relancée : retry borné du gestionnaire d'erreurs par défaut de Spring Kafka.
- `ticketflow.events.publisher=log` remplace la publication Kafka par un log (utilisé par les tests).

## Émission
- `BookingConfirmedListener` → `TicketIssuer.issue(event)` ; `/dev/booking-confirmed` appelle la même méthode
  (hors `/api/**`, jamais exposé par la Gateway).
- **Idempotence** : contrainte unique sur `booking_id`. Rejeu (même message ou même réservation republiée) → billet
  existant, rien n'est republié ; même `bookingId` avec un autre `eventId`/`customerId` → conflit. Deux livraisons
  simultanées → un seul billet (`TicketIssuerConcurrencyTest`, 10 threads).
- Code : `TKT-XXXX-XXXX-XXXX`, 60 bits de `SecureRandom` (alphabet Crockford) : non prédictible, sans donnée personnelle.
- `ticketflow.ticket.issued` est publié **après** le commit, une seule fois (pas encore d'outbox : un échec de
  publication est journalisé, le billet reste).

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

## Lancer / démo
```powershell
# Config Server (8888) et Kafka démarrés au préalable (docs/equipe/00-etat-du-projet.md, section 5)
$env:TICKET_HMAC_SECRET="demo-secret-for-local-run-only-0123456789abcdef"
.\mvnw.cmd -pl services/ticket-service spring-boot:run "-Dspring-boot.run.profiles=local"

$msg = '{"eventId":"3f0c2a52-6d1e-4a1f-9b7c-2f5a1e8d4c10","eventType":"BookingConfirmed","eventVersion":1,' +
       '"occurredAt":"2026-11-15T12:00:00Z","bookingId":1,"payload":{"eventId":7,"customerId":42}}'
Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg  # 201
Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg  # 200, même billet
Invoke-RestMethod http://localhost:8086/api/tickets/1
```

Par Kafka (sans booking-service) :
```powershell
docker exec -i kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 `
  --topic ticketflow.booking.confirmed --property parse.key=true --property key.separator="|"
# puis coller : 2|{"eventId":"0b6f...","eventType":"BookingConfirmed","eventVersion":1,"occurredAt":"2026-11-15T12:00:00Z","bookingId":2,"payload":{"eventId":7,"customerId":42}}
```

## Tests
`.\mvnw.cmd -B -ntp -pl services/ticket-service -am verify` (24 tests, sans broker) : signature (vecteur commun
partagé avec checkin-service, aller-retour, contenu falsifié, autre clé, formats invalides, secret absent), codes,
API (émission, lecture, rejeu, conflit, 404, message invalide), listener Kafka (émission, redélivrance, messages
ignorés), contrats (message `BookingConfirmed` complet accepté, enveloppe `TicketIssued`), livraisons concurrentes,
câblage Kafka par défaut, endpoint de simulation absent hors profil `local`.
