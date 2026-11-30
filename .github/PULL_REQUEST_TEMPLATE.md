## Périmètre

<!-- Décrire brièvement les services/fichiers touchés. -->

- [ ] Je ne modifie que mes dossiers (`services/<mes-services>`, `frontend/src/app/<mon-domaine>`)
- [ ] Je n'ai pas touché aux fichiers partagés (`pom.xml` racine, `contracts/`, `infra/`, `.github/`, gateway, config, discovery, customer, event, booking)

## Changements

<!-- Liste courte : endpoints, événements, config, tests. -->

## Intégration (note à l'intégrateur)

- Routes gateway :
- Ports :
- Topics consommés :
- Topics produits :
- Clés de configuration :
- Bloc Compose / healthcheck :
- Commande de démo :

## Vérifications

- [ ] Rebase sur `origin/develop`
- [ ] `.\mvnw.cmd -B -ntp -pl services/<m1>,services/<m2> -am verify` vert
- [ ] Tests ajoutés pour chaque comportement et cas d'erreur
- [ ] Aucun secret (token, clé, mot de passe) dans le diff
- [ ] README du/des service(s) à jour
- [ ] CI verte

## Remarques

<!-- Points ouverts, limites connues, décisions à valider. -->
