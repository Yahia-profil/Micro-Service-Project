# ADR 0003 : Données transmises au modèle et confidentialité

- **Statut** : Accepté pour le périmètre `ai-assistant-service`
- **Contexte** : L'assistant doit répondre à partir des données d'événements et de réservations sans exposer de secrets ni effectuer d'actions d'écriture.
- **Décision** : Limiter strictement les outils de `ai-assistant-service` à la lecture seule (`event-service` et `booking-service`), refuser explicitement toute demande de confirmation, paiement, annulation ou modification de profil, et ne transmettre au `LlmClient` que le contexte strictement nécessaire à la réponse (sans données de paiement, mots de passe ni jetons dans les logs).
- **Conséquences** : Réduction des risques de fuite de données et garantie qu'aucune écriture métier ne peut être déclenchée par l'assistant.