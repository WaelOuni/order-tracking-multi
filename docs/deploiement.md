# Déployer et vérifier Order Tracking

Le parcours commence dans [les spécifications](../SPECS.md). Une version candidate doit passer les tests, être empaquetée **une seule fois**, puis être vérifiée en préproduction avec la même image qui sera déployée en production. Conserver son digest, le SHA Git, la configuration, les migrations appliquées et les résultats des contrôles.

| Cible | Contenu | Stockage |
| --- | --- | --- |
| [Vercel Hobby](../frontend/README.md) | Console Vite statique, en démo ou connectée à une API HTTPS | Navigateur en démo. MongoDB via l’API en mode connecté |
| Docker Compose local | Console servie par Spring, API, MongoDB, Kafka KRaft | Volumes Docker locaux |
| Kubernetes | Deux répliques de la même image applicative, un Service interne et des sondes | MongoDB et Kafka externes à fournir |

Vercel Hobby convient à la démonstration personnelle non commerciale. Une JVM en service permanent, le relais d’évènements, le job planifié et les deux services de données exigent un environnement dédié. Vérifier les conditions et quotas du [plan Hobby](https://vercel.com/docs/plans/hobby). Les ressources externes et un cluster peuvent être payants.

## 1. Démarrer en local

Depuis la racine du dépôt, avec Docker Engine, BuildKit et Compose v2 récents, utiliser un terminal Bash. Pour garder les identifiants en mémoire le temps d’un atelier, définir ces variables dans le même terminal.

```bash
export APP_SECURITY_USER=api-user
export APP_SECURITY_PASSWORD="$(openssl rand -hex 24)"
export HTTP_PORT=8080
docker compose config --quiet
docker compose up --build --wait --wait-timeout 180
docker compose ps
curl -fsS "http://127.0.0.1:$HTTP_PORT/actuator/health/readiness"
BASE_URL="http://127.0.0.1:$HTTP_PORT" bash scripts/smoke.sh
```

Le test nécessite Bash, curl, jq et les utilitaires Linux usuels. Il crée deux commandes de test dans la base ciblée. Réserver ce test à des environnements de validation. Ouvrir `http://127.0.0.1:8080/` et saisir les deux valeurs dans la console. Changer `HTTP_PORT` en cas de conflit. Pour retrouver les identifiants d’une session à l’autre, on peut aussi copier [le modèle](../.env.example) dans `.env`, choisir un mot de passe aléatoire et restreindre les droits du fichier. Compose lit ce fichier automatiquement. Les scripts shell attendent des variables exportées. Dans Compose les variables du terminal ont priorité.

### Chemin d’une requête

1. Le navigateur charge les fichiers compilés de React depuis Spring, puis interroge `/api/orders` sur la même origine. Le port publié pointe vers le port 8080 interne.
2. Le service utilise le DNS du réseau Compose pour joindre `mongo:27017`. Chaque commande porte aussi ses évènements en attente. L’indisponibilité momentanée du broker peut donc retarder la diffusion après une écriture réussie.
3. Le relais utilise `kafka:29092`. Le broker renvoie cette adresse aux clients du réseau Compose et `127.0.0.1:9092` à ceux de l’hôte. Ces deux adresses annoncées évitent qu’un client ne tente de joindre un nom absent de son DNS après avoir reçu les métadonnées Kafka.

```bash
# Observer un évènement après avoir créé une commande.
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:29092 --topic order.status.changed \
  --from-beginning --max-messages 1 --timeout-ms 30000

docker compose logs --tail 100 order-tracking
docker compose down
```

`down` conserve les volumes. Une suppression explicite des volumes efface les commandes et le journal Kafka. Les ports Mongo et Kafka écoutent uniquement sur le loopback de l’hôte. Le broker unique en clair et la base locale sans authentification supposent une machine de développement de confiance. Pour travailler sur Java en dehors de Docker, garder les variables du premier bloc, démarrer `docker compose up --wait mongo kafka` puis lancer `KAFKA_SECURITY_PROTOCOL=PLAINTEXT ./mvnw spring-boot:run`.

### Ce que fait le Dockerfile

- Node 24 exécute `npm ci` avec le verrou de dépendances, puis TypeScript et Vite. Les fichiers `.env` sont exclus par [la liste de fichiers autorisés](../.dockerignore). Une valeur `VITE_*` finit dans le bundle public.
- Le JDK 25 et le wrapper Maven intègrent les ressources de la console au JAR. Les montages BuildKit permettent de modifier temporairement les sources pendant le build, sans écrire dans le dépôt. Seuls les résultats copiés hors de ces montages persistent dans les couches. Les caches npm et Maven accélèrent les téléchargements. Les tests s’exécutent séparément en CI, avec un démon Docker disponible pour Testcontainers.
- Le JRE Temurin exécute le JAR sous l’UID 10001. La JVM reçoit directement SIGTERM. Le système de fichiers de l’application est en lecture seule sous Compose et Kubernetes, avec un espace temporaire dédié à `/tmp`. Le tas Java peut utiliser jusqu’à 60 % de la mémoire limitée du conteneur. Mesurer aussi la mémoire native des buffers Netty, piles, classes et bibliothèques.

## 2. Préparer la promotion

1. Valider la CI du commit, les [migrations et les index](migration.md), puis le plan de retour arrière. Faire un essai de restauration de la base et vérifier la compatibilité des consommateurs avec les nouveaux évènements.
2. Déclencher le workflow manuel [release.yml](../.github/workflows/release.yml) sur la branche `main` après validation. Le workflow rejoue les contrôles, puis publie sous le tag `sha-<SHA Git complet>` l’image qui a passé les parcours HTTP et navigateur. Relever le digest OCI de l’image `ghcr.io/waelouni/order-tracking-multi`. Un tag peut changer de cible. Le digest `sha256:…` désigne le contenu à promouvoir. Vérifier que les nœuds ont accès à l’image, via `imagePullSecrets` si le paquet est privé.
3. Prévoir un cluster Kubernetes maintenu, des nœuds compatibles avec l’architecture publiée, un CNI qui applique les NetworkPolicies et assez de ressources pour **trois** pods pendant la transition. Le manifeste utilise notamment le hook `preStop.sleep`. Validation de schéma proposée avec Kubernetes 1.36.
4. Fournir MongoDB avec réplication, TLS, sauvegardes et accès limités à la base de l’application. Provisionner le topic Kafka `order.status.changed`, choisir la réplication en fonction du nombre de brokers et limiter les droits du producteur. Le profil de connexion prévu est SASL_SSL avec mécanisme PLAIN. La chaîne de certification doit être reconnue par la JVM. Vérifier le DNS, le routage, la rotation des identifiants et la synchronisation des horloges entre nœuds.

## 3. Préparer le namespace et les secrets

Vérifier le contexte avant chaque opération. Exécuter d’abord ce parcours sur un cluster de préproduction.

```bash
kubectl config get-contexts
export KUBE_CONTEXT=mon-contexte-preproduction
kubectl --context "$KUBE_CONTEXT" create namespace order-tracking
```

Confier la création de `order-tracking-secrets` dans ce namespace au gestionnaire de secrets de la plateforme. Le [Deployment](../deploy/k8s/deployment.yaml) déclare les cinq clés requises. Une clé manquante bloque le démarrage.

| Clé | Valeur attendue |
| --- | --- |
| `APP_SECURITY_USER` | Identifiant HTTP Basic dédié à cette installation |
| `APP_SECURITY_PASSWORD` | Mot de passe aléatoire de forte entropie |
| `MONGODB_URI` | URI complète incluant authentification, options TLS et nom de base |
| `KAFKA_BOOTSTRAP_SERVERS` | Liste d’hôtes et ports séparés par des virgules |
| `KAFKA_SASL_JAAS_CONFIG` | Configuration JAAS complète du producteur, fournie par le service Kafka |

Pour un premier essai, on peut créer ce Secret depuis un fichier protégé **hors du dépôt**, avec une paire `CLE=valeur` brute par ligne, sans guillemets autour de la valeur. Conserver les guillemets internes de JAAS et son point-virgule terminal. Ne pas utiliser le fichier Compose local en production.

```bash
kubectl --context "$KUBE_CONTEXT" -n order-tracking create secret generic order-tracking-secrets \
  --from-env-file="$FICHIER_SECRETS"
```

Le codage Base64 d’un Secret est réversible. Restreindre les permissions RBAC, activer le chiffrement au repos et éviter les secrets dans les logs, les arguments du shell et les artefacts CI. Les variables d’environnement sont lues au démarrage. Après rotation, relancer progressivement les pods avec `kubectl rollout restart`, en gardant les anciens accès valides pendant la transition.

## 4. Vérifier et déployer

```bash
# Sans cluster, vérifier le rendu et les types Kubernetes.
kubectl kustomize deploy/k8s | kubeconform -strict -summary -kubernetes-version 1.36.0

# Renseigner un digest publié et l’origine exacte de la console, sans chemin.
export DIGEST=sha256:REMPLACER_PAR_64_CARACTERES_HEXADECIMAUX
export ORIGINE=https://console.example.com
bash scripts/deploy.sh "$KUBE_CONTEXT" "$DIGEST" "$ORIGINE" --render
bash scripts/deploy.sh "$KUBE_CONTEXT" "$DIGEST" "$ORIGINE"
# Après vérification du contexte, du rendu et des prérequis, appliquer.
bash scripts/deploy.sh "$KUBE_CONTEXT" "$DIGEST" "$ORIGINE" --apply
kubectl --context "$KUBE_CONTEXT" -n order-tracking get pods,svc,pdb
kubectl --context "$KUBE_CONTEXT" -n order-tracking port-forward service/order-tracking 18080:80
```

Le script remplace le tag de développement `local` et l’origine factice. La validation serveur vérifie les contraintes du cluster. Elle ne prouve ni la connectivité aux dépendances ni la validité des identifiants. Dans un second terminal, contrôler `curl -fsS http://127.0.0.1:18080/actuator/health/readiness`. En préproduction, utiliser aussi `BASE_URL=http://127.0.0.1:18080 bash scripts/smoke.sh` avec les identifiants de cet environnement. Vérifier ensuite une lecture et une écriture par la passerelle, les évènements publiés et les métriques avant la promotion.

### Exposition et périmètre réseau

Le Service `ClusterIP` est privé. Pour publier la console ou connecter Vercel, configurer la passerelle HTTPS du cluster vers `order-tracking.order-tracking.svc.cluster.local:80`. Fournir DNS et certificat, rediriger HTTP vers HTTPS et limiter le débit. N’autoriser sur le point d’entrée public que les chemins utiles, par exemple `/api/` pour une console sur Vercel. Garder métriques, sondes et documentation technique sur le réseau interne. Vérifier que les flux NDJSON ne sont pas tamponnés par le proxy.

La [NetworkPolicy](../deploy/k8s/network-policy.yaml) admet les pods du namespace applicatif et ceux des namespaces portant le label `order-tracking-client=true` sur le port TCP 8080. Restreindre les droits de modification de ces labels. Étiqueter uniquement les namespaces de confiance de la passerelle et du collecteur de métriques. Les autorisations de plusieurs politiques s’additionnent. Les destinations externes dépendent de la plateforme, à laquelle revient le filtrage sortant vers DNS, Mongo et Kafka.

En mode connecté, configurer `VITE_API_BASE_URL` vers l’origine HTTPS de l’API, `VITE_DEMO=false` puis reconstruire la console Vercel. Autoriser côté Spring l’origine HTTPS exacte de la console. CORS est un filtre du navigateur, distinct de l’authentification. HTTP Basic sous TLS avec un compte commun convient à cet exemple. Pour des utilisateurs réels, prévoir identités individuelles, contrôle d’accès aux commandes, journal d’audit et rotation des secrets avant toute ouverture.

## 5. Observer et revenir en arrière

- La sonde de démarrage laisse environ 180 secondes à la JVM. La sonde de vie surveille l’application. La sonde de disponibilité inclut MongoDB et retire un pod du routage si la base devient inaccessible. Kafka est découplé par l’outbox. Surveiller séparément les échecs de publication et l’âge du plus ancien évènement en attente.
- La stratégie de mise à jour conserve deux pods disponibles tant que le nouveau reste indisponible. Le budget de perturbation exige au moins un pod lors d’une éviction volontaire. Il ne couvre ni une panne de nœud ni une région entière. La répartition sur plusieurs hôtes est préférentielle.
- En cas de redémarrages, inspecter `kubectl describe pod`, les événements et `kubectl logs --previous` dans le bon contexte. Examiner les 5xx, les latences p95, la mémoire et le débit, puis comparer à l’état avant déploiement. L’endpoint `/actuator/prometheus` exige une authentification.
- Pour rétablir la dernière version validée, redéployer le digest précédent avec sa configuration depuis le commit correspondant. En urgence, si les anciens ConfigMaps existent et que les secrets et schémas sont compatibles, revenir à la révision précédente du Deployment.

```bash
kubectl --context "$KUBE_CONTEXT" -n order-tracking rollout history deployment/order-tracking
kubectl --context "$KUBE_CONTEXT" -n order-tracking rollout undo deployment/order-tracking
kubectl --context "$KUBE_CONTEXT" -n order-tracking rollout status deployment/order-tracking --timeout=5m
```

Un retour du Deployment ne restaure ni les données Mongo, ni les secrets, ni les évènements déjà livrés. Vérifier le fonctionnement des deux révisions pendant le déploiement progressif. Après rétablissement, rejouer les contrôles de disponibilité et de lecture et rapprocher les évènements en attente des accusés Kafka.
