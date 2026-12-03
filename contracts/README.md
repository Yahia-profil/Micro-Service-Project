# Contracts — API et événements

Ce dossier contient les contrats **partagés** entre services. Il est réservé à
l'intégrateur (`@Yahia-profil`) : une PR qui le modifie est relue par lui avant merge.

## Structure

    contracts/
    ├── openapi/      # un fichier <service>.yaml par API REST
    └── events/       # un fichier <topic>.json (schéma de l'enveloppe + payload)

Les règles ci-dessous s'appliquent à tout nouveau contrat.

## Règles

1. **Contrat d'abord** : le contrat est mergé avant le code qui l'implémente.
2. **Rétro-compatible** : on ajoute des champs, on n'en retire pas et on ne change pas
   leur type sans nouvelle version.
3. **Pas de module Java partagé** : chaque service recopie les DTO utiles (records) avec
   `@JsonIgnoreProperties(ignoreUnknown = true)`. Le contrat est la source de vérité, pas
   une dépendance Maven.
4. **Erreurs** : `ProblemDetail` (RFC 9457) pour les nouveaux services, sauf `booking`
   qui conserve les corps vides exigés par les TP4/TP5.
5. **Topics Kafka** : noms, partitions, clés et groupes sont figés dans
   `docs/equipe/02-kafka-et-topics.md`. Un topic n'est jamais versionné par son nom.

## Enveloppe d'événement

Tous les messages publiés sur les topics `ticketflow.*` utilisent la même enveloppe :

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

- `eventId` : UUID, clé d'idempotence (contrainte unique côté consommateur).
- `eventVersion` : entier ; incrémenté uniquement pour un changement incompatible.
- `occurredAt` : ISO-8601 UTC.
- `payload` : contenu propre à l'événement, documenté dans `contracts/events/`.

Le topic compacté `ticketflow.booking.status` porte un état courant avec la clé
`bookingId`. Son schéma décrit ce format. Les transitions métier restent publiées
séparément et alimentent notamment l'audit.

## Vérification côté PR

- Le contrat correspond au code et aux tests.
- Aucun champ requis supprimé.
- Un test de contrat (Karim) vérifie que la réponse réelle respecte le YAML.
