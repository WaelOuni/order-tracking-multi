# Migrer depuis Java 21 et Spring Boot 3.4

Ce dépôt part du commit `faa0729`. L’objectif est de conserver les quatre
opérations HTTP et la collection `orders` tout en changeant le modèle
d’exécution, la sécurité et le mode de publication.

## Déployer les parcours de retour

Les quatre opérations d’origine restent accessibles. Deux routes ajoutent
les [compteurs et la préparation en lot](workflows.md). Les anciens évènements
sans `shipment` restent lisibles. Un transporteur absent dans un historique
signifie que personne ne l’a renseigné.

Les trois nouveaux statuts nécessitent une précaution au déploiement.
Mettre d’abord à jour les lecteurs MongoDB, les clients de l’API et les
consommateurs Kafka qui utilisent une énumération fermée. Attendre la fin
du remplacement des anciennes instances avant d’autoriser l’ouverture de
retours. Pour une première migration, bloquer temporairement les changements
de statut au niveau de la passerelle ou planifier une fenêtre de maintenance.
Après la première écriture d’un retour, revenir à une version capable de lire
les huit statuts. Une ancienne version qui n’en connaît que cinq pourrait
échouer à la lecture des documents concernés.

## Versions et critères de choix

| Composant | Base initiale | Choix de la migration | Raisonnement |
| --- | --- | --- | --- |
| Java | 21 | 25 LTS | Support long et version identique pour la compilation, les tests et l’image |
| Maven | Installation locale | 3.10.3 par wrapper | Distribution contrôlée par empreinte SHA-256. Sous Unix, installer unzip pour utiliser le ZIP vérifié |
| Spring Boot | 3.4.2 | 4.2.0 | Version stable publiée sur Maven Central. Le parent aligne Spring, Reactor, les pilotes, Kafka et JUnit |
| HTTP et données | MVC, MongoTemplate | WebFlux, Reactor Netty, ReactiveMongoTemplate | Retour de publishers et pilote Mongo réactif |
| OpenAPI | springdoc MVC 2.8 | springdoc WebFlux 3.3.0 | Prise en charge de Boot 4 et du modèle WebFlux |
| Tests | JUnit 5 et Cucumber 7 | JUnit 6, Cucumber 8.1.0, Testcontainers 2 | Exécution via JUnit Platform. Intégrations isolées dans Failsafe |
| Console | Node 20, React 18, Vite 6 | Node 24 LTS, React 19.3.1, Vite 8.4.4, TypeScript 6.0.3 | Versions de production compatibles avec le linter et verrouillées par npm |
| Données locales | Services à fournir | MongoDB 8.0.40 et Kafka 4.3.2 KRaft | Même moteur et même broker dans Compose et les tests. Pilote Kafka géré par Boot |

Les références sont [pom.xml](../pom.xml), [le wrapper](../.mvn/wrapper/maven-wrapper.properties),
[le verrou npm](../frontend/package-lock.json) et [Compose](../docker-compose.yml).
Les images Node et Temurin suivent leur famille LTS. Pour reproduire à l’identique
une version de l’application, déployer l’image publiée par digest. Si une politique
de construction exige des bases immuables, épingler aussi leurs digests et assurer
leur renouvellement pour les correctifs de sécurité.

### Changements de code à repérer

- Les ports du service exposent `Mono` et `Flux`. Le domaine reste indépendant
  de Spring et de Reactor. `Order` est un record immuable. Toute transition
  renvoie un nouvel objet à conserver.
- Le serveur utilise `SecurityWebFilterChain`, une authentification Basic sans
  session et des corps JSON obligatoires sur POST et PUT. L’absence de formulaires
  et la liste CORS stricte font partie des hypothèses de cette configuration CSRF.
  Réexaminer cette décision si l’authentification ou les formats acceptés changent.
- Les modules Boot 4 sont explicites, notamment `spring-boot-starter-kafka`.
  La sérialisation des valeurs utilise Jackson 3. L’ancien HTML Swagger a été
  remplacé par l’interface standard de springdoc. Vérifier `/swagger-ui.html`
  et `/v3/api-docs` après migration.
- La liste JSON reste disponible. L’option NDJSON s’active avec l’en-tête
  `Accept`. Les mauvais filtres reçoivent 400 et les identifiants invalides
  sont refusés à la création. Consulter [le contrat](../SPECS.md).

## Configuration à reprendre

| Variable | Effet |
| --- | --- |
| `APP_SECURITY_USER`, `APP_SECURITY_PASSWORD` | Obligatoires. Remplacer tout ancien mot de passe de démonstration et éviter `:` dans le nom |
| `MONGODB_URI` | La propriété Boot est maintenant `spring.mongodb.uri`. Inclure le nom de la base. Pour une réplication, vérifier les garanties d’écriture choisies, par exemple `w=majority` |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_SECURITY_PROTOCOL` | Définir les adresses atteignables par les pods. SASL_SSL est la valeur par défaut. PLAINTEXT est réservé au laboratoire isolé |
| `KAFKA_SASL_MECHANISM`, `KAFKA_SASL_JAAS_CONFIG` | Mécanisme et configuration d’authentification. Charger les accès depuis le gestionnaire de secrets |
| `KAFKA_ORDER_STATUS_TOPIC` | Topic par défaut `order.status.changed`. `acks=all` et l’idempotence sont configurés côté producteur. L’ancienne variable `KAFKA_ACKS` n’est plus lue |
| `APP_OUTBOX_DELAY`, `APP_OUTBOX_LEASE` | Délai entre passages et durée de réservation. Valeurs initiales 2 s et 60 s |
| `APP_JOBS_STALEORDERCOMPLETIONCRON` | Expression Spring à six champs en UTC. `-` désactive la clôture automatique. La clé YAML est `app.jobs.stale-order-completion-cron` |
| `APP_CORS_ALLOWED_ORIGINS` | Origines exactes séparées par une virgule. Ajouter seulement la console HTTPS autorisée |
| `VITE_DEMO`, `VITE_API_BASE_URL` | Variables publiques du build frontend. Supprimer les anciennes variables Vite contenant des accès. Renouveler toute valeur ayant figuré dans un bundle public |

## Première migration des commandes

1. **Sauvegarder et tester la restauration.** Utiliser une copie de la collection
   en préproduction. Vérifier les dates BSON, la présence de l’historique et la
   correspondance entre le statut courant et sa dernière entrée. Échantillonner
   les anciens identifiants avant de généraliser la bascule.
2. **Préparer les consommateurs.** Le JSON Kafka conserve `orderId`,
   `customerId`, `status` et `updatedAt`. Ajouter la prise en charge des champs
   `eventId` et `sequence` et des anciens messages qui en sont dépourvus.
   Le producteur n’envoie plus d’en-tête de type Java. Les clients reposant
   sur cet en-tête devront préciser le type de désérialisation. Vérifier aussi
   la lecture de la date ISO 8601. La première séquence reçue pour une commande
   historique peut être supérieure à 1.
3. **Créer les index** dans la bonne base avec [le script mongosh](../scripts/mongo-indexes.js).
   L’exemple ci-dessous vise la base de test de Compose. Pour un autre serveur,
   employer un compte de migration habilité et un canal de connexion protégé.

   ```bash
   docker compose exec -T mongo mongosh --quiet order_tracking \
     --eval "$(cat scripts/mongo-indexes.js)"
   docker compose exec -T mongo mongosh --quiet order_tracking \
     --eval 'printjson(db.orders.getIndexes())'
   ```

   Un index existant de même définition sous un nom différent peut nécessiter
   une intervention. Comparer les définitions avant de créer ou de retirer un
   index. Les tris par date utilisent `_id` pour départager les égalités. Le
   troisième index aide le batch et les filtres par statut. L’index partiel
   limite la recherche du relais aux documents ayant une tête de file.
   Les recherches par sous-chaîne et les grands décalages de pagination
   peuvent rester coûteux. Examiner `explain("executionStats")` avec des
   données représentatives avant d’adopter un moteur de recherche spécialisé
   ou une pagination par curseur.
4. **Coordonner la bascule.** Pendant la première montée de version, suspendre
   les écritures et les tâches de l’ancienne génération et laisser finir les
   envois. L’ancien code remplace le document entier et ignore les champs
   `outbox` et `nextAttemptAt`. Une coexistence en écriture pourrait effacer
   les messages en attente. Éviter cette coexistence même pendant une mise
   à jour progressive.
5. **Tester avant de rouvrir.** Lire une ancienne commande puis tester en
   préproduction un changement autorisé. L’écriture initialise la file si elle
   est absente. Aucun message historique n’est réémis automatiquement. Vérifier
   la lecture des événements et l’absence de retard anormal avant de rouvrir
   les écritures. Les déploiements suivants peuvent être progressifs tant que
   les deux versions restent compatibles.

Le mapping `@Id String` historique traite les identifiants hexadécimaux de
24 caractères comme des ObjectId BSON, avec restitution en minuscules. Le filtre
convertit `_id` en texte pour inclure ces documents. Pour garder strictement la
casse des nouveaux identifiants, préférer des références métier comme `ORD-42`.
Une migration explicite des clés est nécessaire avant de changer de convention
sur les anciennes données. Mongo conserve les instants à la milliseconde.

## Vérifications d’exploitation et repli

Consulter le compteur Prometheus `order_outbox_deliveries_total` par étiquette
`result`, le nombre de commandes en attente et l’âge du plus ancien message.
Une hausse continue des erreurs ou une file vieillissante appelle une vérification
du broker, des accès et du format des messages. Exemple de diagnostic en lecture
seule dans mongosh, sans afficher les identifiants des clients.

```javascript
db.orders.countDocuments({ "outbox.0": { $exists: true } })
db.orders.aggregate([
  { $match: { "outbox.0": { $exists: true } } },
  { $project: { _id: 0, first: { $arrayElemAt: ["$outbox.updatedAt", 0] } } },
  { $sort: { first: 1 } }, { $limit: 1 }
])
```

Pour revenir à une version antérieure à l’outbox, suspendre les écritures,
vider et rapprocher les messages avec les consommateurs avant d’autoriser
l’ancien code à écrire. Si la file ne peut pas être drainée, conserver les
documents et privilégier une correction compatible. Restaurer une sauvegarde
sans réconcilier Kafka peut réintroduire des doublons ou perdre des écritures
récentes. Voir aussi [le retour arrière Kubernetes](deploiement.md).
