# TicketFlow

**TicketFlow est le projet de billetterie en ligne de notre équipe.** Il permet de trouver un événement, de réserver des places, de simuler un paiement et de présenter un billet QR à l’entrée.

## Fonctionnalités

| Espace | Actions |
| --- | --- |
| Visiteur | Consulter le catalogue et filtrer par ville, catégorie ou mot-clé |
| Client | Créer un compte, modifier son profil, réserver, reprendre un paiement en attente, télécharger son billet, consulter ses factures et notifications, gérer son inscription en file d’attente et interroger l’assistant |
| Administrateur | Créer, modifier, publier et clôturer des événements, gérer les promotions, contrôler les billets QR, rechercher les factures et consulter les ventes et le remplissage |

## Lancer la démonstration

Installez Git, Docker Desktop et PowerShell. Démarrez Docker Desktop, puis exécutez les commandes suivantes. La version fonctionnelle de la démo est sur `develop`.

```powershell
git clone --branch develop https://github.com/Yahia-profil/Micro-Service-Project.git
cd Micro-Service-Project
powershell -ExecutionPolicy Bypass -File infra/start-demo.ps1
```

Ouvrez [TicketFlow en local](http://127.0.0.1:4200/). Le premier lancement construit les images, peuple le catalogue et crée le code de réduction `DEMO10`. Les comptes de démo et les scénarios de test sont décrits dans le [guide de démonstration](https://github.com/Yahia-profil/Micro-Service-Project/blob/develop/docs/demo.md). Les paiements et l’envoi des notifications sont simulés dans cet environnement.

## Architecture et tests

L’interface Angular utilise un service de session web et Spring Cloud Gateway. Les services Java 21 et Spring Boot utilisent Eureka pour la découverte, Spring Cloud Config pour leur configuration, OpenFeign pour les appels synchrones et Kafka pour les échanges asynchrones. Les services métier utilisent H2, et les comptes de la démo web utilisent SQLite.

- `frontend/` contient l’interface Angular et le service de session web.
- `services/` contient les microservices.
- `infra/` contient Docker Compose, les scripts de démo et le test de bout en bout.
- `contracts/` et `docs/` contiennent les contrats d’API, le cahier des charges et la documentation.

Pour lancer les tests Maven, installez Java 21 puis exécutez `./mvnw.cmd -B -ntp verify` à la racine du dépôt. Avec la démo démarrée et Node.js 24 installé, exécutez `node infra/smoke-demo.mjs` pour vérifier le parcours de bout en bout.

## Équipe TicketFlow

| Membre | Périmètre |
| --- | --- |
| Yahia Toutiya | Paiement, audit et intégration |
| Karim Mekouar | Billets QR et contrôle des entrées |
| Saki Ayman | Notifications, file d’attente et coordination du frontend |
| Zoubaidi Yazid | Facturation, reporting et scénarios de démonstration |
| Meriem El Bachir | Promotions, assistant et décisions d’architecture |

Le projet s’appuie sur un socle pédagogique Spring Cloud pour lequel nous remercions Khadija Ahaidous. Le développement et l’intégration de cette version de TicketFlow sont assurés par l’équipe ci-dessus.
