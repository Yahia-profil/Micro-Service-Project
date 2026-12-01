# Infrastructure locale

`docker-compose.yml` contient le socle TicketFlow (config, discovery, gateway, customer,
event, booking) **et Kafka** (mode KRaft, image `apache/kafka:4.0.0`).

## Démarrer uniquement Kafka (recommandé au début)

```powershell
docker compose -f infra/docker-compose.yml up -d kafka
powershell -ExecutionPolicy Bypass -File infra/kafka-init.ps1
docker exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list
```

L'initialisation crée les topics du registre (`docs/equipe/02-kafka-et-topics.md`) de
façon idempotente (`--if-not-exists`) et applique `cleanup.policy=compact` sur
`ticketflow.booking.status`.

## Démarrer tout le socle

```powershell
docker compose -f infra/docker-compose.yml up -d --build
```

Les services compilés dans Compose utilisent `kafka:9092`. Un service lancé sur la
machine (IntelliJ, `spring-boot:run`) utilise `localhost:9092`.

Le profil `core` correspond au socle démarré par défaut. Le profil `stubs` ajoute
les modules d'équipe disponibles sans secret de signature. Le profil `full` ajoute
aussi le paiement et l'audit. Le conteneur `kafka-init` crée les topics après le
contrôle de santé du broker.
Le [scénario de démonstration](../docs/demo-payment-audit.md) active le paiement distant,
les événements de réservation et les routes locales de démonstration du gateway.
Compose utilise le profil natif de Config Server et les fichiers de `infra/config`.
Pour utiliser le dépôt de configuration Git, définir `CONFIG_SERVER_PROFILE=git`
et, si nécessaire, `CONFIG_GIT_URI` avant de démarrer les conteneurs.

Avec le profil `full`, activer `GATEWAY_DEMO_ROUTES_ENABLED=true` pour les routes
`/api/pricing/**` et `/api/assistant/**`. L'assistant se met en service avec
`ASSISTANT_ENABLED=true` et utilise le fournisseur stub par défaut.

La consultation d'une réservation par l'assistant est désactivée par défaut.
Pour l'activer, configurez `ASSISTANT_BOOKING_LOOKUP_ENABLED=true`,
`ASSISTANT_AUTH_ISSUER_URI` et `ASSISTANT_AUTH_AUDIENCE`. Le fournisseur
d'identité doit attribuer la claim numérique `customer_id` côté serveur.
L'endpoint de statut vérifie le jeton et la propriété de la réservation.

Pour que `POST /api/bookings` applique un `promoCode` facultatif, fournir
`PRICING_REDEMPTION_TOKEN` (32 caractères minimum) à Compose depuis l'environnement.
Booking utilise le prix catalogue vérifié et consomme la promotion lors de la création
de la réservation. Le quota est donc consommé même si la réservation expire ensuite.
Une promotion inconnue, expirée ou épuisée conserve le tarif normal. Si le pricing
est injoignable avant la consommation, le tarif normal s'applique également.
En cas de réponse perdue, Booking rejoue la même consommation. Si le résultat
reste incertain, la création renvoie `202` avec `promotionPending=true`. Rejouez
la création avec la même clé ou la demande de paiement sur la même réservation.
Le paiement attend le montant définitif et la retenue conserve sa durée initiale.
La route de consommation interne ne passe pas par le Gateway.

La création de promotions requiert l'en-tête `X-Pricing-Admin-Token`.
Configurez `PRICING_ADMIN_TOKEN` dans l'environnement avec un secret distinct du
jeton de consommation et d'au moins 32 caractères.

Pour ajouter les deux services de billetterie, combinez les profils `full` et
`admission`. Fournissez la même valeur de `TICKET_HMAC_SECRET` aux deux services
(au moins 32 caractères). Les deux volumes `ticket-data` et `checkin-data`
montent `/data`. Ce profil utilise une seule instance de check-in. Ses routes
de simulation restent disponibles uniquement sous le profil Spring `local`.
Pour passer par le Gateway, configurez `ADMISSION_PROFILE=secured`,
`TICKETFLOW_AUTH_ISSUER_URI` et `TICKETFLOW_AUTH_AUDIENCE`. Les services valident le
JWT relayé par le Gateway. L'émetteur doit attribuer `customer_id` (numérique) aux
clients et inclure `checkin-agent` dans la claim `roles` des agents.

## Adresses et listeners

Deux listeners sont déclarés, car un listener unique ne peut pas annoncer à la fois
`kafka:9092` (réseau Docker) et `localhost:9092` (machine) :

- `PLAINTEXT` écoute sur 9092 et annonce `kafka:9092` ;
- `EXTERNAL` écoute sur 9094 dans le conteneur et annonce `localhost:9092` ;
  le port 9092 de la machine est mappé sur 9094 (`"9092:9094"`).

C'est la correction du YAML du TP6 : deux listeners sur le même port font échouer le
démarrage (`Each listener must have a different port`).

## Données

Le volume nommé `kafka-data` conserve les topics et messages :

```powershell
docker compose -f infra/docker-compose.yml stop kafka    # conserve
docker compose -f infra/docker-compose.yml down          # conserve le volume
docker compose -f infra/docker-compose.yml down -v       # efface les données
```

La création automatique de topics est désactivée : sans `kafka-init`, un topic manquant
produit une erreur explicite au lieu d'un topic mal configuré.

## Bases de ticket-service et checkin-service

Les deux services utilisent une base **H2 fichier** dans `TICKETFLOW_DATA_DIR`, fixé à `/data` dans leur image :
monter un volume sur **`/data`** de chaque conteneur (`ticket-service.mv.db`, `checkin-service.mv.db`). Une base
par instance. checkin-service lit aussi `TICKETFLOW_INSTANCE_ID` (groupe Kafka des révocations) : une valeur
distincte par instance, stable entre les redémarrages.

## Scénario de redémarrage (ticket-service + checkin-service)

```bash
bash infra/restart-scenario.sh            # compile, puis rejoue le scénario
SKIP_BUILD=1 bash infra/restart-scenario.sh
```

Démarre son propre broker jetable (`tf-restart-kafka`, port 19092, supprimé à la fin) et lance les deux jars
(profil `local`, sans Config Server ni Eureka, ports 18086/18087). Émet des billets, en scanne un, en révoque un,
coupe Kafka (un `TicketIssued` reste en attente, l'entrée passe en 503), arrête et relance les deux services sur les
mêmes bases et les mêmes groupes, rallume Kafka, puis vérifie : billet toujours consultable, second scan 409,
billet révoqué refusé, entrée rouverte, message en attente publié avec le même `eventId`. Code de sortie non nul
au premier écart (journaux et bases conservés). Prérequis : Docker, curl, JDK 21+ ; fonctionne sous Git Bash.

## Propriété

`infra/` est réservé à l'intégrateur (`@Yahia-profil`). Les topics se modifient dans
`kafka-init.sh` + le registre, jamais à la main sur le broker.
