# Vérifier le déploiement et mesurer le temps de réponse

Lancer les commandes à la racine du dépôt, sur une **instance de test** de
l’API Spring reliée à MongoDB. La démo autonome de Vercel fonctionne dans le
navigateur et ne fournit aucun de ces endpoints.

## Vérification de bout en bout

Utiliser Bash, curl et jq. Si les variables d’authentification sont déjà
exportées dans le terminal ou injectées en CI, seules la sélection de
l’URL et la dernière commande sont nécessaires.

```bash
export BASE_URL=http://localhost:8080
read -r -p 'Utilisateur de test > ' APP_SECURITY_USER
read -r -s -p 'Mot de passe de test > ' APP_SECURITY_PASSWORD
echo
export APP_SECURITY_USER APP_SECURITY_PASSWORD
./scripts/smoke.sh
```

Attendre que l’API soit prête. Pour un port Compose différent, adapter
`BASE_URL`. En dehors de la boucle locale, utiliser HTTPS pour protéger les
identifiants Basic.

Le [script](../scripts/smoke.sh) vérifie les sondes, le document OpenAPI et
le refus des appels anonymes. Il crée ensuite deux commandes pour un client
aléatoire, prépare la première et relit son historique. Il demande la liste
NDJSON triée par date de création décroissante. La seconde commande doit
arriver en tête, même si la première a été modifiée en dernier.

Une erreur interrompt le script avec un code non nul. Chaque passage conserve
deux commandes `smoke-…` dans la base et peut déclencher des messages Kafka.
La réception de ces messages est contrôlée séparément par les tests
d’intégration.

## Charge légère et reproductible

Installer [Grafana k6](https://grafana.com/docs/k6/latest/set-up/install-k6/)
et conserver les mêmes variables exportées.

```bash
k6 run --no-usage-report scripts/load.js
```

Le [scénario](../scripts/load.js) simule deux lecteurs pendant 30 secondes.
Chaque utilisateur demande la première page de dix commandes, attend la fin
de la réponse puis patiente une seconde. Il n’effectue aucune écriture. Si
le serveur ralentit, le débit baisse aussi.

| Mesure | Seuil de départ | Interprétation |
| --- | --- | --- |
| `http_req_duration` | `p(95)<1000` | Le 95ᵉ percentile des durées HTTP reste sous une seconde. |
| `http_req_failed` | `rate<0.01` | Moins de 1 % des requêtes échouent au sens de k6. |
| `checks` | `rate==1` | Chaque réponse doit être un HTTP 200 avec une page JSON conforme. |

Ces seuils pédagogiques rendent un écart visible via le code de sortie de
k6. Une base vide peut donner une mesure trompeuse. Pour comparer deux
versions, conserver le même jeu de données et les mêmes ressources, chauffer
la JVM, répéter le scénario et relever le débit avec le p95. Un essai aussi
court ne permet pas de déduire la capacité maximale du service.
