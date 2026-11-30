# Mise en place GitHub — point de départ commun

Objectif : que chaque personne parte du **même `develop`**, avec les mêmes droits et les
mêmes règles, sans jamais pousser directement sur `main` ou `develop`.

Ce document décrit les actions du propriétaire du dépôt (Yahia). `develop` et le squelette
des 10 modules sont poussés ; il reste les collaborateurs et la protection de branche.

## 1. `develop` (fait)

La branche est publiée et suit `origin/develop`. Pour un futur nouveau clone :

```powershell
git checkout develop
git pull
```

Vérifier sur GitHub : `develop` existe et contient `docs/equipe/`, `infra/`,
`contracts/` et les 10 modules.

## 2. Ajouter les collaborateurs

GitHub → dépôt `Yahia-profil/Micro-Service-Project` → **Settings → Collaborators → Add people**.
Rôle : **Write** (ni Admin, ni Maintain).

| Personne | Pseudo GitHub | Rôle |
|---|---|---|
| Yahia Toutiya | `Yahia-profil` | Admin (propriétaire) |
| Karim Mekouar | à compléter | Write |
| Saki Ayman | à compléter | Write |
| Zoubaidi Yazid | à compléter | Write |
| Meriem El Bachir | à compléter | Write |

Chacun pousse ensuite depuis **son** compte ; personne n'utilise les identifiants d'un
autre.

## 3. Protéger `main` et `develop`

**Settings → Branches → Add branch protection rule** (ou Rulesets), pour `main` **et**
`develop` :

- [ ] Require a pull request before merging.
- [ ] Require approvals : **1** (Yahia relit).
- [ ] Dismiss stale approvals when new commits are pushed.
- [ ] Require status checks to pass : sélectionner **CI / build**.
- [ ] Require branches to be up to date before merging.
- [ ] Require conversation resolution.
- [ ] Do not allow bypassing the above settings (même pour l'admin, dans la mesure du
      possible).
- [ ] Interdire le force-push sur `develop` (le force-with-lease reste possible sur les
      branches personnelles).

`main` ne reçoit que des merges depuis `develop` en fin de sprint.

## 4. CODEOWNERS

Le fichier `.github/CODEOWNERS` déclare `@Yahia-profil` propriétaire des fichiers
partagés (`pom.xml`, `contracts/`, `infra/`, `.github/`, gateway, config, discovery,
customer, event, booking).

À faire quand les pseudos sont connus :

- [ ] compléter les lignes commentées pour les 10 nouveaux modules ;
- [ ] activer **Require review from Code Owners** dans la protection de `develop`.

Une PR qui touche un fichier partagé ne peut pas être mergée sans la revue de son
propriétaire.

## 5. Dépôt de configuration

Dépôt séparé : `https://github.com/Yahia-profil/ticketflow-config` (branche `main`).

- [ ] Vérifier que les 4 collaborateurs peuvent le **lire** (public en lecture, ou
      collaborateurs ajoutés).
- [ ] Aucun secret dedans : uniquement des propriétés (`server.port`, Eureka, timeouts,
      breaker, Kafka).
- [ ] Chaque dev clone le dépôt et définit `CONFIG_GIT_URI` avant de lancer le
      config-server.
- [ ] La config définitive d'un nouveau service est ajoutée par Yahia dans ce dépôt
      (pas dans le dépôt de code).

## 6. CI

`.github/workflows/ci.yml` lance `./mvnw -B -ntp verify` sur chaque PR et sur `main`.
Quand les modules seront ajoutés au `pom.xml` racine, ils seront construits
automatiquement.

- [ ] Vérifier qu'une PR de test déclenche bien **CI / build**.
- [ ] Rendre ce check obligatoire dans la protection de branche.

## 7. Tableau de suivi (recommandé)

GitHub → **Projects** : un tableau avec une carte par service (10 cartes) et les colonnes
`À faire`, `En cours`, `En revue`, `Terminé`. Chaque PR référence sa carte.

## 8. Vérification finale (PR à blanc)

1. Créer une branche `test/protection` avec une modification minuscule.
2. Ouvrir une PR vers `develop`.
3. Vérifier : CI lancée, revue obligatoire, merge bloqué sans approbation.
4. Fermer la PR et supprimer la branche.

## Rappels

- Jamais de `git push origin main` ni `git push origin develop` direct.
- Une branche par personne : `feature/<domaine>`, créée depuis `develop`.
- Rebase sur `origin/develop` avant d'ouvrir la PR.
- Aucun secret (token Telegram, clé IA) dans le dépôt : variables d'environnement ou
  `.env` ignoré.
