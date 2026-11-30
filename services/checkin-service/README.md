# checkin-service

Port **8087** · package `com.ticketflow.checkinservice` · H2 en mémoire · client Eureka + Config · Kafka.
Contrôle les billets à l'entrée : vérifie le `qrPayload` signé par ticket-service et **n'admet chaque billet qu'une fois**.

| Méthode | Chemin | Rôle | Réponses |
|---|---|---|---|
| POST | `/api/checkins` | scan d'un billet `{"qrPayload": "..."}` (+ `eventId`, `gate` optionnels) | 201 admis, 400, 409 déjà utilisé, 422 mauvais événement |
| GET | `/api/checkins?eventId=` | entrées d'un événement, la plus ancienne d'abord | 200 (liste, éventuellement vide), 400 |
| GET | `/api/checkins/{ticketCode}` | entrée enregistrée pour ce billet | 200, 404 |

Erreurs au format RFC 9457 (`application/problem+json`). Chaque refus de scan porte un champ **`reason`** que le
scanner peut afficher :

| `reason` | HTTP | Cas |
|---|---|---|
| `INVALID_TICKET` | 400 | signature fausse, autre clé, QR illisible ou format inconnu (message volontairement vague) |
| `ALREADY_CHECKED_IN` | 409 | billet déjà passé ; la réponse donne `checkedInAt` et `gate` du premier passage |
| `WRONG_EVENT` | 422 | seulement si la porte envoie `eventId` : billet authentique mais pour un autre événement (il reste utilisable à la bonne porte) |

Une requête mal formée (`qrPayload` absent ou vide, `eventId` ≤ 0) donne aussi 400, sans `reason`.

`404 billet inconnu` (fiche) : la vérification étant locale, un QR correctement signé correspond forcément à un billet
émis ; un QR inconnu est donc un QR invalide (400). Le 404 s'applique à `GET /api/checkins/{ticketCode}`.

## Vérification
- **Locale, sans appel à ticket-service** : copie de `signing/TicketSigner` (contrat `TF1`, voir le README de
  ticket-service), HMAC-SHA256, comparaison à temps constant. Les portes fonctionnent même si ticket-service est tombé.
- Ordre : signature → événement (si fourni) → premier passage.
- **Un seul passage** : contrainte unique sur `ticket_code`. Le même QR scanné à plusieurs portes au même instant
  (capture d'écran partagée) n'admet qu'une personne (`CheckInConcurrencyTest`, 10 threads) ; les autres reçoivent 409.
- Aucune donnée personnelle : le QR ne contient pas le client, checkin-service ne le connaît pas.

## Kafka

| Sens | Topic | `eventType` | Clé |
|---|---|---|---|
| produit | `ticketflow.ticket.checked-in` | `TicketCheckedIn` v1 | `bookingId` |

Enveloppe commune (`contracts/events/envelope.schema.json`), payload : `eventId` (l'événement), `ticketCode`, `gate`,
`checkedInAt`. Publié **après** le commit, une fois par entrée (pas encore d'outbox : un échec de publication est
journalisé, l'entrée reste). `ticketflow.events.publisher=log` remplace Kafka par un log (tests).

## Copie du signataire
`signing/TicketSigner` est une copie de celui de ticket-service (seul le package diffère). Un **vecteur de test commun**
(`GOLDEN_QR`, calculé avec openssl, indépendamment de Java) est vérifié dans les `TicketSignerTest` **des deux
services** : si l'une des copies dérive, un des deux builds casse.

## Secret HMAC
Même clé que ticket-service : `ticketflow.ticket.hmac-secret`, alimentée par **`TICKET_HMAC_SECRET`** (≥ 32 caractères),
**valeur identique** aux deux services, sinon tous les billets sont refusés. Jamais dans Git ; le service refuse de
démarrer sans elle. En local : copier `src/main/resources/application-local.yml.example` vers `application-local.yml`
(ignoré par Git).

## Lancer / démo
```powershell
# Config Server et Kafka démarrés ; même secret pour les deux services
$env:TICKET_HMAC_SECRET="demo-secret-for-local-run-only-0123456789abcdef"
.\mvnw.cmd -pl services/ticket-service spring-boot:run "-Dspring-boot.run.profiles=local"   # 8086
.\mvnw.cmd -pl services/checkin-service spring-boot:run                                    # 8087

$msg = '{"eventId":"3f0c2a52-6d1e-4a1f-9b7c-2f5a1e8d4c10","eventType":"BookingConfirmed","eventVersion":1,' +
       '"occurredAt":"2026-11-15T12:00:00Z","bookingId":1,"payload":{"eventId":7,"customerId":42}}'
$t = Invoke-RestMethod -Method Post http://localhost:8086/dev/booking-confirmed -ContentType application/json -Body $msg
$scan = @{ qrPayload = $t.qrPayload } | ConvertTo-Json
Invoke-RestMethod -Method Post http://localhost:8087/api/checkins -ContentType application/json -Body $scan  # 201
Invoke-RestMethod -Method Post http://localhost:8087/api/checkins -ContentType application/json -Body $scan  # 409
Invoke-RestMethod "http://localhost:8087/api/checkins?eventId=7"
```

## Tests
`.\mvnw.cmd -B -ntp -pl services/checkin-service -am verify` (18 tests, sans broker) : signature (vecteur commun,
falsification, autre clé, formats invalides, secret absent), API (admission + publication, QR seul, second scan,
billet falsifié, mauvais événement, requête invalide, liste par événement, consultation), contrat de l'enveloppe
`TicketCheckedIn`, câblage Kafka par défaut, scans simultanés du même billet.

## Limite connue
Pas de révocation : une réservation annulée après émission garde un billet valide. Le registre Kafka prévoit que
ticket-service consomme `ticketflow.booking.cancelled` ; pour refuser ces billets à l'entrée, checkin-service devrait
aussi apprendre les billets annulés (changement de contrat à valider avec l'intégrateur).
