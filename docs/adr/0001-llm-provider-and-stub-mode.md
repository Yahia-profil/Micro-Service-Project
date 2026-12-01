# ADR 0001 : Fournisseur IA et mode stub par défaut

- **Statut** : Proposé (fournisseur cloud non encore figé)
- **Contexte** : `ai-assistant-service` doit fournir des réponses informatives en lecture seule sans bloquer le parcours de réservation si l'IA ou le réseau est indisponible.
- **Décision** : Isoler l'accès au modèle derrière l'interface `LlmClient` avec une implémentation `StubLlmClient` active sans clé API et `assistant.enabled=false` par défaut. Tout fournisseur cloud (ex. via Spring AI) fera l'objet d'une validation préalable sur le coût, la confidentialité, la région, la latence et la politique de rétention.
- **Conséquences** : Le service démarre et se teste hors ligne sans clé secrète dans Git ; une panne du fournisseur retourne une réponse d'indisponibilité sans impact sur les réservations.