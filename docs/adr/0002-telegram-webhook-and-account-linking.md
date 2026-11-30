# ADR 0002 : Adaptateur Telegram (`POST /api/telegram/webhook`) et liaison de compte

- **Statut** : Proposé (choix définitif webhook vs polling et liaison à confirmer avec l'équipe)
- **Contexte** : `ai-assistant-service` est l'unique adaptateur du Bot API Telegram pour des questions autorisées en lecture seule.
- **Décision** : Exposer un point d'entrée HTTP `POST /api/telegram/webhook` optionnel et isolé dans `ai-assistant-service`, alimenté par variable d'environnement pour le jeton (`TELEGRAM_BOT_TOKEN`, jamais committé). L'accès aux informations de réservation d'un client devra reposer sur une liaison explicite et révocable entre l'identifiant Telegram et le compte client.
- **Conséquences** : Aucun secret dans le dépôt ; l'indisponibilité de Telegram n'affecte jamais `event-service`, `booking-service` ou `pricing-service`.