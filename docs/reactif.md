# Comprendre le suivi réactif, une commande à la fois

Le fil conducteur est la préparation de `ORD-42`. Elle existe déjà au statut
`CREATED`. L’opérateur saisit « Emballage vérifié » et demande `PACKED`.
On veut empêcher deux préparations concurrentes d’écraser l’historique et
pouvoir prévenir les consommateurs même si Kafka est temporairement indisponible.

## 1. Un retour de méthode ne signifie pas que le travail est terminé

Dans [le contrôleur](../src/main/java/com/example/ordertracking/adapter/in/rest/OrderTrackingController.java),
`updateStatus` retourne un `Mono<OrderResponse>`. Un *publisher* décrit une
source de signaux. Une *souscription* relie un consommateur à cette source.
Le consommateur demande des éléments avec `request(n)`. La source peut
répondre par des valeurs, se terminer normalement ou signaler une erreur.
Après une fin ou une erreur elle ne peut plus émettre. Le consommateur peut
aussi annuler la souscription.

| Type | Valeurs | Exemple |
| --- | --- | --- |
| `Mono<Order>` | 0 ou 1 | La recherche Mongo d’un identifiant inconnu se termine sans valeur |
| `Flux<Order>` | 0 à plusieurs | Une page de commandes, parfois vide |
| `Mono<Void>` | Aucune valeur | La livraison Kafka signale sa fin ou son échec |

WebFlux s’abonne à la chaîne qui produit la réponse. Si le contrôleur appelait
lui-même `subscribe()`, il créerait une exécution indépendante, difficile à
annuler et susceptible de démarrer deux fois. Un `block()` immobiliserait
un thread pendant les entrées-sorties. Le code laisse WebFlux et le planificateur
Spring piloter leurs propres souscriptions.

## 2. Les étapes du PUT

```mermaid
sequenceDiagram
    participant C as Client
    participant W as WebFlux
    participant S as Service
    participant M as MongoDB
    participant R as Relais
    participant K as Kafka
    C->>W: PUT /api/orders/ORD-42/status
    W->>S: updateStatus(ORD-42, PACKED, note, null)
    S->>M: Lire ORD-42
    M-->>S: CREATED
    S->>S: Valider et produire un nouvel instantané
    S->>M: Si CREATED, modifier statut + historique + outbox
    M-->>S: Une ligne modifiée
    S-->>W: Commande PACKED
    W-->>C: HTTP 200
    R->>M: Réserver la tête d’une file éligible
    R->>K: Publier avec la clé ORD-42
    K-->>R: Accusé
    R->>M: Retirer uniquement cet eventId
```

Cette chronologie illustre une exécution possible. Le relais est indépendant
de la réponse HTTP dès que MongoDB a accepté l’écriture.

Dans [OrderTrackingService](../src/main/java/com/example/ordertracking/application/service/OrderTrackingService.java),
l’opération principale se lit de gauche à droite.

```java
return getById(orderId).flatMap(order -> transition(order, target, note));
```

- `getById` convertit une fin sans valeur en erreur métier via `switchIfEmpty`.
  Un timeout Mongo reste une erreur technique. Une panne ne devient jamais
  une réponse « commande introuvable ».
- `transitionTo` est une fonction du [domaine](../src/main/java/com/example/ordertracking/domain/model/Order.java).
  Elle construit un nouvel instantané et ajoute une entrée d’historique.
  Une transition interdite déclenche un conflit et la sauvegarde ne démarre pas.
- La sauvegarde retourne déjà un `Mono<Order>`. `flatMap` compose cette
  deuxième opération. Utiliser `map` ici produirait un `Mono<Mono<Order>>`.
- En sortie, convertir un objet en DTO est synchrone. `map(mapper::toResponse)`
  suffit. Le DTO n’expose aucun état technique du relais.

Sur le POST, `Mono.defer` calcule l’instant et crée la commande à la
souscription. Deux souscriptions redéclencheraient l’insertion. Le rôle de
`defer` est de retarder le travail, il ne déduplique aucune requête.

## 3. Liste, pression en retour et annulation

Ouvrir [OrderMongoAdapter](../src/main/java/com/example/ordertracking/adapter/out/mongo/OrderMongoAdapter.java).
Les critères, le tri, le décalage et la limite sont transmis à MongoDB.
Le pilote réactif fournit le flux de documents. Le mapping vers le domaine
puis vers les DTO s’effectue élément par élément.

Le client React demande `application/json` et lit une page complète.
Avec `Accept: application/x-ndjson`, WebFlux peut envoyer chaque objet suivi
d’un saut de ligne dès qu’il est disponible. L’option `-N` de curl désactive
le tampon de sortie côté client. Un proxy intermédiaire peut encore tamponner
la réponse. Une fois les en-têtes HTTP envoyés, une erreur peut interrompre
le flux sans changer le code HTTP déjà reçu.

La *backpressure* exprime la demande en nombre d’éléments entre composants
Reactive Streams. Le pilote et le transport peuvent précharger des lots.
Une demande de un ne garantit donc pas un seul accès réseau ni un seul document
en mémoire. La taille de page plafonnée à 500 reste utile. Une annulation arrête
le travail restant dans la mesure permise par la source. Une écriture déjà
confirmée par Mongo ne peut pas être annulée par la fermeture d’un onglet.

**Exercice.** Dans `pageHonoursDemandAndCancellation`, le test part de zéro,
demande une commande puis annule. Le test HTTP
`streamsNdjsonBeforeCompletionAndPropagatesCancellation` injecte une source
qui émet un objet et ne se termine jamais. Si on insérait un `collectList()`
avant l’encodage, le client attendrait indéfiniment le premier résultat.

## 4. Concurrence et écriture atomique

Un enchaînement « vérifier que l’ID est libre, puis sauvegarder » introduit une
course. Deux requêtes peuvent réussir la vérification avant la première écriture.
Le POST utilise directement `insert` et l’unicité de `_id`. Le perdant reçoit
un 409. Pour le PUT, la requête cible simultanément l’ID et le statut lu.

```javascript
// Représentation simplifiée de l'écriture Mongo, les dates sont des dates BSON.
db.orders.updateOne(
  { _id: "ORD-42", status: "CREATED" },
  {
    $set: { status: "PACKED", updatedAt: now },
    $push: { history: trackingEvent, outbox: event },
    $max: { nextAttemptAt: now }
  }
)
```

MongoDB garantit l’atomicité d’une modification portant sur un seul document.
Si deux lecteurs ont observé CREATED, une seule requête peut encore le trouver
dans cet état. Un résultat sans correspondance produit un conflit. Cette
règle dépend d’un graphe sans cycle. Si le métier autorise un retour à CREATED
ou l’édition de notes sans changer le statut, ajouter une version incrémentée
et vérifier cette version à chaque écriture.

## 5. Envoyer un évènement sans perdre une écriture

Le tableau `outbox` forme une petite file durable par commande. Le graphe
actuel limite son historique à six étapes, retour inclus. Le relais peut donc conserver
tous les messages en attente dans le même document. Pour une entité à mises
à jour illimitées, revoir ce choix et la limite de taille BSON.

1. [MongoOutbox](../src/main/java/com/example/ordertracking/adapter/out/mongo/MongoOutbox.java)
   réserve une commande avec `findAndModify` et repousse `nextAttemptAt` de
   60 secondes. Les autres pods cherchent les files éligibles. Une écriture
   concurrente utilise `$max` pour préserver ce bail.
2. [OutboxRelay](../src/main/java/com/example/ordertracking/batch/OutboxRelay.java)
   fait les réservations en série avec `concatMap`. Il traite au plus 100
   messages par passage et s’arrête à la première recherche vide. Le délai
   par défaut entre deux passages terminés est de deux secondes.
3. [KafkaOrderEventPublisher](../src/main/java/com/example/ordertracking/adapter/out/kafka/KafkaOrderEventPublisher.java)
   construit la future uniquement à la souscription. La récupération initiale
   des métadonnées par `KafkaTemplate.send` peut bloquer. `boundedElastic` isole
   ce point du client Kafka classique. Le résultat de la future est converti en
   signal de fin ou d’erreur. Le pilote Mongo reste réactif de bout en bout.
4. `then(Mono.defer(...))` ne déclenche l’acquittement Mongo qu’après le
   succès de Kafka. La condition sur `outbox.0.eventId` protège l’évènement
   suivant contre un accusé tardif.

| Incident | Conséquence | Réponse attendue |
| --- | --- | --- |
| Mongo refuse le changement | Aucun nouveau message pour ce changement | Renvoyer l’erreur, relire si l’issue du réseau est ambiguë |
| Kafka est indisponible | La commande reste lisible et son évènement reste en attente | Nouvelle tentative après expiration du bail |
| Le pod s’arrête après l’accusé Kafka et avant le retrait Mongo | Kafka peut recevoir deux fois le même message | Dédupliquer durablement par `eventId` côté consommateur |
| Une erreur de sérialisation persiste | La tête bloque les messages suivants de cette commande | Alerter, diagnostiquer et corriger le producteur ou la donnée |

La garantie visée est **au moins une livraison** lorsque les services redeviennent
disponibles. L’idempotence du producteur Kafka ne couvre pas le redémarrage de
l’application entre les deux écritures. La clé `orderId` regroupe les messages
sur une partition pour une topologie stable. La `sequence` aide à détecter une
lacune ou un doublon tardif, par exemple si un bail expire pendant un envoi.
Conserver des horloges synchronisées et choisir un bail plus long que le délai
d’envoi normal. Le débit du relais est volontairement borné, surveiller le retard.

## 6. Deux tâches planifiées

Pour le traitement métier, Spring peut réutiliser le même publisher à chaque
déclenchement. `Flux.defer` recalcule donc la borne avec une `Clock` injectable.
Toutes les 30 minutes UTC, les commandes SHIPPED dont `updatedAt` est strictement
antérieur à la borne de sept jours passent à DELIVERED. `flatMap(..., 4)`
autorise quatre écritures concurrentes par exécution. Le compteur retient les
succès. Un conflit sur une commande déjà traitée n’interrompt pas la série.
Une panne technique remonte et peut interrompre un passage partiellement réalisé.

Le relais de messages est une seconde tâche. Son ordonnanceur Spring à délai
fixe attend la fin de la souscription pour respecter ce délai. Une panne Kafka
prolongée peut retarder d’autres travaux si les tâches partagent un ordonnanceur
à un seul thread. En exploitation, mesurer les durées, isoler les tâches si
nécessaire et dimensionner le relais à partir du débit réel.

## Pour aller plus loin

- [Référence Reactor](https://projectreactor.io/docs/core/release/reference/)
- [Spring WebFlux](https://docs.spring.io/spring-framework/reference/web/webflux.html)
- [Planification réactive Spring](https://docs.spring.io/spring-framework/reference/integration/scheduling.html)
- [Atomicité dans MongoDB](https://www.mongodb.com/docs/manual/core/write-operations-atomicity/)
- [Configuration du producteur Kafka](https://kafka.apache.org/documentation/#producerconfigs)
