# Démo locale de bout en bout

Depuis la racine du projet, démarre Docker Desktop puis exécute :

```powershell
./infra/start-demo.ps1
```

Ouvre [TicketFlow](http://127.0.0.1:4200/). Pour le parcours client, crée un compte ou utilise `client@ticketflow.test` avec la valeur de `DEMO_CLIENT_PASSWORD` dans `infra/.env.ticketflow-demo`. Pour le contrôle et les rapports, utilise `admin@ticketflow.test` avec `DEMO_ADMIN_PASSWORD`. Les mots de passe sont générés au premier démarrage.

L’espace **Profil** permet au client d’enregistrer son nom et son téléphone. L’admin peut créer un brouillon dans **Événements**, modifier ses informations, le publier puis le clôturer. Vérifie depuis le catalogue public que seul l’événement publié y apparaît.

## Paiement approuvé

1. Dans le catalogue, ouvre un événement et relève le total avant de confirmer le paiement simulé.
2. Ouvre **Mes billets** et télécharge le QR. Dans **Mes factures**, recherche le numéro de réservation. Actualise si Kafka traite encore le paiement. Une facture du montant payé apparaît.
3. Connecte-toi comme admin, importe l'image dans **Contrôle** et valide l'entrée. Une deuxième validation du même QR est refusée.
4. Dans **Reporting**, calcule les ventes pour la date du paiement en UTC, puis le remplissage de l'événement. Vérifie les différences avant/après pour isoler cette réservation des données déjà présentes.

## Refus de paiement

Crée une réservation distincte et choisis **Refusé** dans le simulateur. Son statut devient **Paiement refusé**. La recherche par numéro de réservation ne renvoie aucune facture et le montant n'augmente pas les revenus du rapport.

## Service de facturation arrêté

```powershell
docker compose --env-file infra/.env.ticketflow-demo -f infra/docker-compose.yml -f infra/web-compose.yml --profile full --profile admission stop invoice-service
# Réserve, paie et récupère le billet dans le navigateur.
docker compose --env-file infra/.env.ticketflow-demo -f infra/docker-compose.yml -f infra/web-compose.yml --profile full --profile admission start invoice-service
```

L'achat reste disponible. Après redémarrage, la session client retrouve la facture créée à partir du paiement en attente dans Kafka.

## Rejeu

Les tests envoient deux fois les mêmes enveloppes Kafka aux consommateurs et interrogent les API sur leurs bases réelles de test.

```powershell
./mvnw.cmd -B -ntp -pl services/invoice-service,services/reporting-service -am verify
```

Le rejeu laisse une seule facture par paiement. Les nombres de réservations, de billets et d'entrées, les revenus et les places vendues restent identiques. Le test reporting vérifie aussi qu'une annulation retire les places du remplissage.
