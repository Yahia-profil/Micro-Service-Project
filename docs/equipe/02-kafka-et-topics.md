# Kafka — conventions et registre des topics

Document de référence pour tous les services. Il fige les noms **avant** le code :
personne ne crée ni ne renomme un topic hors de `infra/kafka-init.sh`.

État : conventions et infrastructure prêtes (Sprint 0). Les dépendances Spring Kafka
seront ajoutées dans le squelette des modules.

## 1. Règles de nommage

- Format : `ticketflow.<domaine>.<événement>`.
- Minuscules, mots simples ou séparés par un tiret (`sold-out`, `checked-in`).
- **Pas de suffixe `.v1`** : le nom du topic est stable, la version vit dans l'enveloppe
  du message (`eventVersion`).
- Éviter `_` : le topic contient déjà des `.`, et Kafka avertit sur les collisions de
  métriques lorsque `.` et `_` sont mélangés.

Exemples : `ticketflow.payment.succeeded`, `ticketflow.booking.confirmed`,
`ticketflow.ticket.checked-in`.

## 2. Partitions, clés et groupes

- **3 partitions** par défaut pour tous les topics d'événements.
- **1 partition** pour `ticketflow.booking.status` (topic compacté, état courant).
- **Clé = identifiant de l'agrégat** :
  - `bookingId` pour le parcours réservation (payment, booking, ticket) ;
  - `eventId` pour la disponibilité (`event.sold-out`, `seat.released`) ;
  - `code` pour `promo.redeemed`.
- Même clé ⇒ même partition ⇒ ordre garanti pour cet agrégat.
- **Un groupe par service** : `groupId = spring.application.name`
  (`notification-service`, `invoice-service`, `reporting-service`, `audit-service`, …).
  Ne jamais partager un groupe entre deux services.
- Parallélisme maximal d'un groupe = nombre de partitions (3). Un 4e consommateur du
  même groupe reste sans partition.
- Aucun ordre garanti **entre** deux clés différentes.

## 3. Versionnement et enveloppe

Le topic ne change pas ; le message porte la version. Enveloppe commune :

```json
{
  "eventId": "3f0c2a52-6d1e-4a1f-9b7c-2f5a1e8d4c10",
  "eventType": "PaymentSucceeded",
  "eventVersion": 1,
  "occurredAt": "2026-11-16T15:00:00Z",
  "bookingId": 10,
  "payload": { "paymentId": 42, "amount": 500.00 }
}
```

- `eventId` : UUID, clé d'idempotence côté consommateur.
- Modification compatible = ajout de champ (même `eventVersion`).
- Modification incompatible = nouvelle valeur de `eventVersion`, jamais un nouveau topic
  sans validation de l'intégrateur.

## 4. Registre

| Topic | Producteur | Consommateurs (groupe = service) | Partitions | Clé | Nettoyage |
|---|---|---|---|---|---|
| `ticketflow.booking.confirmed` | `booking-service` | `ticket-service`, `notification-service`, `reporting-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.booking.cancelled` | `booking-service` | `ticket-service`, `notification-service`, `waitlist-service`, `reporting-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.booking.expired` | `booking-service` | `notification-service`, `waitlist-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.booking.status` | `booking-service` | lecture d'état (UI, audits) | **1** | `bookingId` | **compact** |
| `ticketflow.payment.succeeded` | `payment-service` | `booking-service`, `invoice-service`, `notification-service`, `reporting-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.payment.failed` | `payment-service` | `booking-service`, `notification-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.ticket.issued` | `ticket-service` | `notification-service`, `reporting-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.ticket.checked-in` | `checkin-service` | `reporting-service`, `audit-service` | 3 | `bookingId` | delete |
| `ticketflow.waitlist.offer` | `waitlist-service` | `notification-service` | 3 | `eventId` | delete |
| `ticketflow.event.sold-out` | `event-service` (adaptateur intégrateur) | `waitlist-service` | 3 | `eventId` | delete |
| `ticketflow.seat.released` | `event-service` (adaptateur intégrateur) | `waitlist-service` | 3 | `eventId` | delete |
| `ticketflow.promo.redeemed` | `pricing-service` | `reporting-service`, `audit-service` | 3 | `code` | delete |

Notes :

- `audit-service` s'abonne à **tous** les topics avec
  `@KafkaListener(topicPattern = "ticketflow\\..*", groupId = "audit-service")`.
- `event-service` publie `event.sold-out` et `seat.released` depuis son outbox. La
  charge utile contient `eventId` et `quantity`. Une offre précède la réservation
  éventuelle et utilise donc le numéro de l'événement comme clé.
- `ticketflow.booking.status` ne sert pas à transporter des événements métier : c'est un
  état compacté (dernier message par clé).

## 5. Idempotence et fiabilité

- Livraison **au moins une fois** : un message peut être relu après un crash.
- Chaque consommateur déduplique sur `eventId` (contrainte unique en base) : rejouer un
  topic ne doit ni doubler un compteur, ni créer une seconde facture, un second billet.
- Côté producteur, l'**Outbox** est la cible (écriture en base + publication fiable) ;
  en attendant, publication après commit avec journalisation.
- Erreur de traitement : ne pas bloquer la partition indéfiniment ; documenter la
  stratégie (retry borné, puis topic d'échec ou traitement manuel).

## 6. Adresses et environnement

| Contexte | Bootstrap |
|---|---|
| Service lancé sur la machine (IntelliJ, `spring-boot:run`) | `localhost:9092` |
| Service lancé dans Docker Compose | `kafka:9092` |

Le broker est dans `infra/docker-compose.yml`. Les deux listeners du TP6 :

- `PLAINTEXT` (interne) écoute sur 9092 et annonce `kafka:9092` ;
- `EXTERNAL` écoute sur 9094 dans le conteneur et annonce `localhost:9092` ;
  le port 9092 de la machine est mappé sur 9094.

Deux listeners ne peuvent pas écouter sur le même port : c'est la correction apportée au
YAML du TP6 (sinon le broker refuse de démarrer).

```powershell
docker compose -f infra/docker-compose.yml up -d kafka
powershell -ExecutionPolicy Bypass -File infra/kafka-init.ps1
docker exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list
```

## 7. Propriété

- Seul l'intégrateur modifie `infra/docker-compose.yml`, `infra/kafka-init.sh` et ce
  document.
- Créer ou renommer un topic est un **changement de contrat** : PR dédiée, mise à jour
  du registre et de l'init, puis merge par l'intégrateur.
- La création automatique de topics est désactivée sur le broker :
  `KAFKA_AUTO_CREATE_TOPICS_ENABLE=false`. Un topic absent = une erreur visible, pas un
  topic créé par accident avec les mauvais réglages.
