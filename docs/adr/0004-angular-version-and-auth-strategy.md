# ADR 0004 : Version Angular et contrôle d'accès côté serveur

- **Statut** : Proposé (version Angular figée lors de la création du frontend ; authentification centralisée en progression)
- **Contexte** : L'interface web Angular passe uniquement par `api-gateway` (`8080`), et les droits d'administration doivent être vérifiés côté serveur.
- **Décision** : Laisser le choix et le verrouillage de version Angular au lead frontend (`Saki Ayman`) lors de l'initialisation du module web, et appliquer les contrôles d'autorisation côté serveur (ex. en-tête/rôle admin sur la création de codes promo dans `pricing-service`, puis intégration progressive de l'authentification centralisée).
- **Conséquences** : Pas de dépendance prématurée à une version non encore figée ; les règles d'accès ne reposent jamais uniquement sur le masquage d'éléments UI.