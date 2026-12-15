# Tester du métier jusqu’au navigateur

Le point de départ est [SPECS.md](../SPECS.md). Pour chaque règle, chercher
le niveau le plus simple qui permet de la faire échouer. Un test du domaine
peut prouver qu’une transition est interdite. Pour démontrer que deux
écritures ne s’écrasent pas, il faut exécuter la requête sur MongoDB.

## Choisir une suite

Depuis la racine du dépôt, avec Java 25 et `unzip` sous Linux.

```bash
./mvnw test
./mvnw -Dtest=OrderTrackingServiceTest test
./mvnw -Dtest=CucumberTest test
./mvnw -Pit verify
```

Sous Windows, remplacer `./mvnw` par `.\mvnw.cmd`. Surefire exécute les
classes `*Test` pendant la phase Maven `test`. Le profil `it` ajoute Failsafe
pour les `*IT` pendant `integration-test` et vérifie leur résultat dans
`verify`. Il faut un démon Docker accessible, suffisamment d’espace et
l’accès aux images. Les dépendances de Compose n’ont pas besoin d’être lancées.
Si Docker est absent, la suite d’intégration doit signaler un échec.
Les rapports se trouvent dans `target/surefire-reports` et `target/failsafe-reports`.

| Vérification | Outil et isolation | Propriété observée |
| --- | --- | --- |
| [Domaine](../src/test/java/com/example/ordertracking/domain/OrderStatusTransitionsTest.java) | JUnit paramétré, sans Spring | Les 64 couples de statuts et l’intégrité des anciens instantanés |
| [Service](../src/test/java/com/example/ordertracking/application/OrderTrackingServiceTest.java) | Mockito, StepVerifier, TestPublisher et horloge fixe | Souscription différée, propagation des erreurs, demande et annulation |
| [HTTP](../src/test/java/com/example/ordertracking/adapter/in/rest/OrderTrackingControllerTest.java) | WebFluxTest, WebTestClient et ports simulés | DTO, sécurité, CORS, filtres, RFC 9457, flux infini et annulation |
| [Publication](../src/test/java/com/example/ordertracking/adapter/out/kafka/KafkaOrderEventPublisherTest.java) et [relais](../src/test/java/com/example/ordertracking/batch/OutboxRelayTest.java) | Future contrôlée et signal Reactor | Accusé requis avant retrait, échecs synchrones et asynchrones |
| [Acceptation](../src/test/resources/features/order_tracking.feature) | Cucumber en français, WebFlux et stockage en mémoire | Dix scénarios lisibles par le métier. Le double enregistre les versions à publier |
| [Intégration](../src/test/java/com/example/ordertracking/integration/OrderTrackingIT.java) | Serveur Netty sur port aléatoire, MongoDB et Kafka Testcontainers | Contrat HTTP réel, persistance, concurrence, ordonnanceur, contenu et clé des messages |
| [Client React](../frontend/src/App.test.tsx) | Vitest, Testing Library et jsdom | Saisie, réponse du client, états visuels et erreurs |
| [Navigateur](../frontend/e2e/) | Playwright sur Chromium | Parcours simulés, démo en mémoire, mobile, exports et parcours réel sur Compose |
| [Vérification après déploiement](../scripts/smoke.sh) | Bash, curl et jq | Sondes, OpenAPI, refus anonyme, création, modification et relecture réelle |
| [Charge](performance.md) | k6, deux lecteurs pendant 30 s | Erreurs HTTP, forme du contenu et latence p95 |
| [Infrastructure](deploiement.md) | Kustomize, Kubeconform et validation serveur | Types de ressources, version de schéma, admission par le cluster cible |

## Retrouver un critère d’acceptation

| Cas de la spécification | Exécution à regarder en priorité |
| --- | --- |
| WF-01 à 03 | [Démo Playwright](../frontend/e2e/demo.spec.ts) pour la sélection et les compteurs. Tests HTTP pour la validation du lot. Le smoke test combine succès et conflit |
| WF-04 à 06 | `packsOnlyEligibleOrdersThenPersistsShipmentAndReturn` relit le suivi et les six messages Kafka. Le parcours [sur Compose](../frontend/e2e/live.spec.ts) couvre le refus et Cucumber les transitions interdites |
| UC-API-01 à 07 | Scénarios de création, doublon, lecture, changement de statut et refus dans Cucumber. Les tests WebFlux détaillent les champs et les erreurs |
| UC-API-08 à 12 | `returnsAJsonArrayByDefaultWithBoundedPagination` et `combinesLiteralFiltersAndPaginatesTiedDatesInBothDirections` |
| RX-01 et RX-02 | `admitsASingleWriterWhenRequestsCompete` synchronise deux clients puis vérifie les codes et la longueur finale de l’historique |
| RX-03 | `pageHonoursDemandAndCancellation`, `streamsNdjsonBeforeCompletionAndPropagatesCancellation` et `streamsOrdersAsNdjson` |
| RX-04 | `concurrentJobsOnlyCompleteOrdersOlderThanSevenDays` utilise une commande exactement à la limite et une autre plus ancienne d’une milliseconde |
| RX-05 | `retriesTheOriginalEventAndKeepsPerOrderKafkaSequence` simule une défaillance du premier envoi, puis lit le vrai topic avec un consommateur Kafka |
| RX-06 et RX-07 | Tests HTTP de sécurité et de validation, contrôle des sondes publiques dans `OrderTrackingIT` |
| UC-UI-01 à 03 et 06 | `order-console.spec.ts` avec réponses HTTP contrôlées puis `live.spec.ts` sur Compose |
| UC-UI-04 à 07 | `demo.spec.ts` vérifie les fichiers téléchargés et l’absence de débordement à 360 px |

## Lire un test Reactor

Un test qui appelle une méthode renvoyant un `Mono` puis inspecte une variable
peut ne déclencher aucune écriture. `StepVerifier` s’abonne au moment de la
vérification, énonce les signaux attendus et échoue si le contrat diffère.

```java
StepVerifier.create(service.listOrders(filters), 0)
        .thenRequest(1)
        .expectNext(NEW_ORDER)
        .thenCancel()
        .verify(Duration.ofSeconds(2));
```

Le zéro fixe la demande initiale. Dans le test complet, `TestPublisher`
mesure la demande reçue par la source et fournit explicitement l’élément.
Le délai maximal protège contre un test bloqué. Pour un instant métier,
injecter une `Clock.fixed`. Pour un accusé asynchrone, commander le signal
avec une future ou un `Sinks.Empty`. Cela évite de deviner une durée de
pause qui deviendrait instable sur une machine plus lente.

### Exercice guidé

Sur une branche d’essai, remplacer temporairement la comparaison Mongo
`lt(before)` par `lte(before)` et exécuter la commande suivante.

```bash
./mvnw -Pit -Dit.test=OrderTrackingIT#concurrentJobsOnlyCompleteOrdersOlderThanSevenDays verify
```

Le test doit détecter la clôture prématurée de la commande à sept jours.
Rétablir `lt` puis relancer la suite. Cet exercice montre pourquoi des
exemples juste de part et d’autre d’une borne sont souvent plus instructifs
que dix exemples éloignés de celle-ci.

## Navigateur et intégration continue

Avec Node 24, depuis `frontend/`, lancer `npm ci`, `npm run lint`,
`npm run build`, `npx playwright install chromium` puis `npm test`.
Sur GitHub Actions, [le script navigateur](../scripts/ci-browser.sh) utilise le Chrome du runner si disponible. Les tests Playwright démarrent deux serveurs Vite sur les ports 5173 et 5174.
Les tests simulés permettent de provoquer un refus 401 ou de vérifier une
requête précise. Le test réel détecte, entre autres, une console absente
du JAR ou une erreur de routage entre l’interface et l’API.

Depuis la racine, sur une pile de test démarrée avec les identifiants
exportés comme dans le [guide de déploiement](deploiement.md).

```bash
export BASE_URL=http://127.0.0.1:8080
./scripts/smoke.sh
npm --prefix frontend run test:live
```

Ces deux commandes créent trois commandes et peuvent produire dix évènements.
Ne pas les diriger vers une base métier. Les tests Java d’intégration utilisent
leurs propres conteneurs. Les contrôles Kubernetes hors ligne ne vérifient ni
le réseau du cluster ni ses secrets. [La CI](../.github/workflows/ci.yml)
enchaîne les contrôles avant un éventuel déclenchement de
[la publication manuelle](../.github/workflows/release.yml).
