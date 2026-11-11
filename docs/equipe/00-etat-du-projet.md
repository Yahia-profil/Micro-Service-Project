# TicketFlow — état du projet et démarrage

Document à lire en premier. Il décrit ce qui existe réellement dans le dépôt
aujourd'hui, puis comment récupérer le travail et commencer.

Dépôts :
- Code : `https://github.com/Yahia-profil/ticketflow.git`
- Configuration : `https://github.com/Yahia-profil/ticketflow-config.git`
- Amont (professeur, lecture seule) : `https://github.com/kahaidous/ticketflow.git`

## 1. Ce qui est livré (TP1 à TP5)

Le socle microservices fonctionne : configuration centralisée, découverte,
gateway, catalogue, réservations avec appel distant et circuit breaker.

| Module | Port | État | Contenu |
|---|---|---|---|
| `config-server` | 8888 | livré | configuration externe, dépôt Git `ticketflow-config` |
| `discovery-server` | 8761 | livré | Eureka |
| `api-gateway` | 8080 | livré | routes `lb://` vers customer, event, booking |
| `customer-service` | 8081 | livré | profils clients, H2 |
| `event-service` | 8082 | livré | catalogue, publication, capacité, `reserve`/`release` atomiques |
| `booking-service` | 8083 | livré | réservations, idempotence, transitions, OpenFeign, circuit breaker |

Branches livrées (déjà poussées sur `origin`) :

| Branche | Contenu |
|---|---|
| `feature/step-01-customer-service` | profil client |
| `feature/step-02-gateway-static` | gateway, route statique |
| `feature/step-03-discovery` | Eureka |
| `feature/step-05-config` | Config Server |
| `feature/step-06-booking-feign` | réservations + OpenFeign |
| `feature/step-08-resilience` | circuit breaker Resilience4J |
| `main` | socle + cahier des charges, PR mergées |

Dernier état : `feature/step-08-resilience` @ `9a44be8`, `verify` complet vert,
58 tests. Le cahier des charges est sur `main` uniquement :
`git show main:docs/CAHIER_DES_CHARGES.md`.

## 2. Ce qui n'existe pas encore

Les 10 nouveaux microservices et le frontend. Aucun n'est encore dans le dépôt :

| Personne | Service 1 | Service 2 |
|---|---|---|
| Yahia Toutiya | `payment-service` (8084) | `audit-service` (8092) |
| Karim Mekouar | `ticket-service` (8086) | `checkin-service` (8087) |
| Saki Ayman | `notification-service` (8085) | `waitlist-service` (8089) |
| Zoubaidi Yazid | `invoice-service` (8088) | `reporting-service` (8091) |
| Meriem El Bachir | `ai-assistant-service` (8093) | `pricing-service` (8090) |

Frontend Angular : transverse, Saki lead, chacun ajoute les pages de ses services.
Kafka : pas encore présent ; Yahia l'ajoute avec le squelette des 10 modules.

Deux manques fonctionnels à connaître (c'est le travail de l'étape suivante) :
- `booking-service` **ne réserve pas encore** les places : il valide l'événement via
  OpenFeign, mais n'appelle pas encore `POST /api/events/{id}/reserve`.
- le paiement est encore simulé dans `booking` (`POST /api/bookings/{id}/payment` avec
  un `outcome` choisi par le client). `payment-service` remplacera ce mode, qui reste
  comme repli (`payment.mode=local`).

## 3. Organisation des branches

- `main` : versions stables (TP livrés).
- `feature/step-*` : historique des TP, on n'y touche plus.
- `develop` : **branche d'intégration du projet**, à créer par Yahia depuis
  `feature/step-08-resilience`. Tout le monde part de là et ouvre des PR vers là.
- Une branche par personne : `feature/<domaine>` (voir chaque fiche).

Yahia, à la création de `develop` :

```powershell
git checkout feature/step-08-resilience
git checkout -b develop
git checkout main -- docs/CAHIER_DES_CHARGES.md
git add docs/CAHIER_DES_CHARGES.md docs/equipe
git commit -m "docs: add the specifications and the team onboarding guides"
git push -u origin develop
```

## 4. Récupérer le projet (jour 1)

Prérequis : JDK 21, Git, IntelliJ IDEA, Maven via le wrapper. Node.js LTS seulement
pour le frontend. Docker Desktop pour la suite.

```powershell
java -version      # 21.x
git --version
```

```powershell
git clone https://github.com/Yahia-profil/ticketflow.git
cd ticketflow
git fetch --all
git checkout develop               # si elle n'existe pas encore :
                                   # git checkout -b develop origin/feature/step-08-resilience
git checkout -b feature/<ton-domaine>
```

Si tu as déjà un clone :

```powershell
git fetch origin
git checkout develop
git pull --ff-only
git checkout -b feature/<ton-domaine>
```

Repo de config (nécessaire pour lancer `config-server`) :

```powershell
git clone https://github.com/Yahia-profil/ticketflow-config.git
```

## 5. Lancer le socle en local

Un terminal par service, dans cet ordre. Le premier doit être prêt avant les autres.

```powershell
# Terminal 1 — configuration (obligatoire en premier)
$env:CONFIG_GIT_URI="https://github.com/Yahia-profil/ticketflow-config.git"
.\mvnw.cmd -pl services/config-server spring-boot:run
```

```powershell
# Terminal 2
.\mvnw.cmd -pl services/discovery-server spring-boot:run

# Terminal 3
.\mvnw.cmd -pl services/event-service spring-boot:run

# Terminal 4
.\mvnw.cmd -pl services/booking-service spring-boot:run
```

Vérifications :

```powershell
Invoke-RestMethod http://localhost:8082/api/events
Invoke-RestMethod http://localhost:8083/api/bookings
Start-Process http://localhost:8761
```

Compiler un module sans lancer le reste :

```powershell
.\mvnw.cmd -B -ntp -pl services/<module> -am verify
```

## 6. Règles de collaboration (le minimum)

- On ne modifie que **ses propres dossiers** `services/<module>` (+ leurs README).
- Fichiers réservés à Yahia : `pom.xml` racine, `contracts/`, `infra/`, `.github/`,
  `api-gateway`, `config-server`, `discovery-server`, `event-service`,
  `booking-service`, README racine.
- Config : localement `application-local.yml` ; la config définitive est ajoutée par
  Yahia dans `ticketflow-config`.
- PR vers `develop`, rebase avant push, un commit = un service.
- Un changement de contrat se fait **avant** le code, en ajout rétro-compatible.

## 7. Pièges connus

| Symptôme | Cause | Solution |
|---|---|---|
| `NoRemoteRepositoryException: ${CONFIG_GIT_URI}` | variable absente | définir `CONFIG_GIT_URI` avant de lancer `config-server` |
| un service ne trouve pas `event-service` | Eureka pas encore enregistré | attendre ~30 s, vérifier <http://localhost:8761> |
| `Unable to rename ...jar to ...jar.original` | service en cours d'exécution | arrêter le service avant `verify`/`package` |
| données disparues au redémarrage | H2 en mémoire | recréer les données de démo |
| `404`/`503` avec un corps vide sur `booking` | choix assumé pour coller aux TP4/TP5 | utiliser `ProblemDetail` sur les nouveaux endpoints uniquement |
| `Invoke-WebRequest` échoue | PowerShell 5.1 | ajouter `-UseBasicParsing` |

## 8. Checklist du premier jour

- [ ] JDK 21, Git et IntelliJ installés, `java -version` vérifié.
- [ ] Dépôt cloné, branche `develop` récupérée, branche personnelle créée.
- [ ] `config-server` lancé avec `CONFIG_GIT_URI`.
- [ ] Eureka, event et booking lancés ; les endpoints répondent.
- [ ] Un module compilé et testé avec `-pl services/<module> -am verify`.
- [ ] Fiche personnelle lue en entier (`docs/equipe/<ton-nom>.md`).
- [ ] Question ou blocage signalé à Yahia avant de coder au hasard.

## 9. Où lire quoi

- `docs/CAHIER_DES_CHARGES.md` : le besoin complet (sur `main`).
- `docs/equipe/<ton-nom>.md` : ton périmètre, tes étapes, ta démo.
- `services/<module>/README.md` : rôle, endpoints, config, tests du service.
- `contracts/` : les contrats d'API partagés (créés avec le squelette).

## 10. Cycle d'intégration d'une PR

Aucun développeur ne pousse directement dans le travail d'un autre. Le flux est toujours :
branche personnelle → PR vers `develop` → revue et merge par Yahia.

Côté développeur :

```powershell
git fetch origin
git rebase origin/develop
.\mvnw.cmd -B -ntp -pl services/<m1>,services/<m2> -am verify
git push --force-with-lease
```

Puis PR vers `develop` avec : périmètre respecté, CI verte, note d'intégration (routes,
config, topics, Compose, démo).

Côté Yahia : relire, ajouter lui-même les fichiers partagés (gateway, `ticketflow-config`,
Compose, README racine), merge (squash), push `develop`, vérifier le parcours réel.

Côté équipe : après chaque merge,

```powershell
git checkout develop
git pull --ff-only
# puis sur sa branche :
git rebase origin/develop
```

Une PR qui touche un fichier partagé est nettoyée : Yahia réapplique ces changements
lui-même. Si `develop` casse, on corrige par une PR de correction, jamais en bloquant ou
en reverting le travail des autres.
