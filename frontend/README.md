# Console de suivi des commandes

L'interface React permet de créer une commande, la retrouver, modifier son
statut, relire son historique et exporter les résultats. Les libellés de la
console reprennent les scénarios [UC-UI-01 à 07](../SPECS.md).

## Essai autonome en trois minutes

Utiliser Node.js 24 LTS à partir de 24.15.0. Depuis la racine du dépôt, sur un
terminal Bash, lancer les commandes suivantes.

```sh
cd frontend
npm ci
VITE_DEMO=true npm run dev
```

Avec PowerShell, exécuter `$env:VITE_DEMO = 'true'` avant `npm run dev` puis
retirer cette variable avec `Remove-Item Env:VITE_DEMO` avant de tester l'API.

1. Ouvrir [localhost:5173](http://localhost:5173). Le badge **Demo · Local data** identifie la simulation.
2. Sélectionner la commande `ORD-1046`, puis **Update Status**. Choisir `PACKED` et saisir une note.
3. Vérifier le nouvel événement dans **Order Snapshot**. Filtrer la liste sur `PACKED` et cliquer sur **Fetch Orders**.
4. Dans **Action log**, choisir `Updated` et exporter le CSV. Recharger la page pour retrouver les dix commandes initiales.

Pour essayer la sélection en lot, le suivi d’un colis et la réception d’un retour,
suivre [le parcours guidé](../docs/workflows.md).

La démo vit en mémoire dans chaque onglet. Elle ne demande aucun compte,
n'appelle aucune API et n'exécute ni Kafka ni le traitement planifié. Utiliser
des données fictives. Pour travailler sur les flux Reactor et la persistance,
lancer la pile complète du [guide principal](../README.md).

## Mode connecté

L'image Docker sert la console et l'API sur la même origine. Ouvrir la racine
de l'application, puis entrer les identifiants configurés côté serveur dans
`APP_SECURITY_USER` et `APP_SECURITY_PASSWORD`. La première lecture de la
liste vérifie les identifiants. Le bouton **Sign out** ferme la session locale.

Pour développer l'interface indépendamment, démarrer l'API sur le port 8080
et lancer `npm run dev` dans `frontend/`. Le proxy de développement relaie
`/api` vers `http://localhost:8080`. Pour une autre adresse, mettre dans
`frontend/.env.local` une ligne telle que `VITE_API_BASE_URL=http://localhost:8090`.
Redémarrer Vite après modification. Une adresse configurée explicitement
court-circuite le proxy et nécessite une configuration CORS côté serveur.

| Variable Vite | Par défaut | Effet |
| --- | --- | --- |
| `VITE_DEMO` | Désactivé | La chaîne exacte `true` active les données fictives |
| `VITE_API_BASE_URL` | Vide | Origine de l'API sans suffixe `/api`. Vide pour rester sur la même origine |

**Tout ce qui commence par `VITE_` peut se retrouver dans les fichiers publics.**
Ne jamais y placer de mot de passe, de clé ni de jeton. L'application n'écrit
les identifiants ni dans `localStorage` ni dans `sessionStorage`.

## Vercel Hobby pour une démo personnelle

L'offre [Hobby](https://vercel.com/docs/plans/hobby) est destinée à un usage
personnel non commercial, sous réserve de ses quotas. Le projet Vercel sert
uniquement les fichiers statiques. Le cluster Kubernetes et les services de
données ont leurs propres besoins d'hébergement et de financement.

1. Dans Vercel, importer le dépôt GitHub et choisir une branche qui contient cette version. Définir **Root Directory** sur `frontend` et le framework sur Vite.
2. Choisir Node.js 24.x. [vercel.json](vercel.json) configure `npm ci`, `npm run build` et le dossier de sortie `dist`.
3. Ajouter `VITE_DEMO=true` pour les déploiements Preview et Production. Laisser `VITE_API_BASE_URL` vide. Déployer.
4. Sur l'URL HTTPS générée, rejouer l'essai ci-dessus. Dans l'onglet Réseau du navigateur, les actions de suivi ne doivent générer aucun appel `/api`.

Pour connecter l'interface à une API déjà disponible en HTTPS, définir
`VITE_DEMO=false` et `VITE_API_BASE_URL=https://api.example.org` avec le vrai
domaine. Sur l'API, ajouter l'origine exacte de la console, sans chemin ni
barre finale, à `APP_CORS_ALLOWED_ORIGINS`. Limiter cette autorisation aux
domaines de confiance. Redéployer pour que Vite incorpore les variables, puis
vérifier la connexion et les réponses aux requêtes `OPTIONS` et `GET`.
Conserver le mode démo sur les aperçus publics.

Vérification locale du rendu statique de la démo avant publication, depuis `frontend/`.

```sh
VITE_DEMO=true npm run build
npm run preview
```

`npm run preview` sert le dernier build. En mode connecté, utiliser l'adresse
explicite de l'API si les deux services n'ont pas la même origine.

## Vérifications automatisées

```sh
npm run lint
npm run build
npm run test:unit
npx playwright install chromium
npm run test:e2e
```

- `npm test` enchaîne les deux suites. Fermer les serveurs locaux des ports 5173 et 5174 avant Playwright. Sur une machine Linux vierge, `npx playwright install --with-deps chromium` installe également les bibliothèques nécessaires au navigateur.
- Pour employer un Chromium déjà installé, définir `CHROMIUM_PATH=/usr/bin/chromium` devant la commande de test, en adaptant son chemin.
- Le test réel `npm run test:live` requiert une instance dédiée avec UI et API, ainsi que les variables **exportées** `BASE_URL`, `APP_SECURITY_USER` et `APP_SECURITY_PASSWORD`. Exemple pour une pile Docker de test locale avec les identifiants déjà exportés, `BASE_URL=http://127.0.0.1:8080 npm run test:live`. Il écrit une commande `e2e-<UUID>` dans la base et déclenche les événements associés. Utiliser une base de test jetable.

Pour réviser, consulter [le parcours métier](docs/DOMAIN.md) puis
[les décisions techniques et les tests](docs/TECHNICAL.md).
