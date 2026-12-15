# Order Tracking – Functional Specs (QA)

This document lists the functional use cases that must be tested end-to-end.  
System under test: Spring Boot API + React UI.

## Environments

- Backend base URL: `http://localhost:8080`
- Frontend base URL: `http://localhost:5173`
- Auth: HTTP Basic (use configured `APP_SECURITY_USER` / `APP_SECURITY_PASSWORD`)
- MongoDB: configured via `MONGODB_URI`
- Kafka: configured via `KAFKA_*` env vars (optional for testing UI flows)

## API Endpoints

- `POST /api/orders`
- `GET /api/orders/{id}`
- `PUT /api/orders/{id}/status`
- `GET /api/orders` (filters + pagination + sorting)
- `GET /api/orders/stats/by-status` (global counts)
- `POST /api/orders/batch/pack` (up to 25 distinct order IDs)

## Status Values

Valid statuses:
- `CREATED`
- `PACKED`
- `SHIPPED`
- `DELIVERED`
- `CANCELLED`
- `RETURN_REQUESTED`
- `RETURNED`
- `RETURN_DECLINED`

Invalid status example: `UPDATED`

## Use Cases (API)

### UC-API-01 Register Order (Happy Path)
**Given** a new `orderId` and `customerId`  
**When** `POST /api/orders`  
**Then** response status `201` and body contains:
- `id == orderId`
- `customerId == customerId`
- `status == CREATED`
- non-null `createdAt`, `updatedAt`

### UC-API-02 Register Order (Duplicate)
**Given** an existing `orderId`  
**When** `POST /api/orders` with same `orderId`  
**Then** error response with message `"Order already exists: {orderId}"`

### UC-API-03 Track Order (Happy Path)
**Given** an existing `orderId`  
**When** `GET /api/orders/{id}`  
**Then** status `200` with full order data.

### UC-API-04 Track Order (Not Found)
**When** `GET /api/orders/{id}` for missing order  
**Then** status `404` with problem response.

### UC-API-05 Update Status (Happy Path)
**Given** an existing order  
**When** `PUT /api/orders/{id}/status` with valid next status  
**Then** status `200` and body reflects new status + updated history.

### UC-API-06 Update Status (Invalid Status)
**When** `PUT /api/orders/{id}/status` with invalid status (e.g. `UPDATED`)  
**Then** status `400` and message about invalid enum value.

### UC-API-07 Update Status (Invalid Transition)
**Given** invalid transition (e.g. `CREATED -> DELIVERED`)  
**When** `PUT /api/orders/{id}/status`  
**Then** status `409` and business rule violation message.

### UC-API-08 List Orders (Basic)
**When** `GET /api/orders`  
**Then** status `200` and returns a list (default size <= 50).

### UC-API-09 List Orders (Filters)
**When** `GET /api/orders?orderId=o-1`  
**Then** all returned orders contain `o-1` in ID.

**When** `GET /api/orders?customerId=c-1`  
**Then** all returned orders contain `c-1` in customerId.

**When** `GET /api/orders?status=SHIPPED`  
**Then** all returned orders have status `SHIPPED`.

### UC-API-10 List Orders (Pagination)
**When** `GET /api/orders?page=0&size=10`  
**Then** returns at most 10 results.

**When** `GET /api/orders?page=1&size=10`  
**Then** returns next page (if any).

### UC-API-11 List Orders (Sorting)
**When** `GET /api/orders?sortBy=updatedAt&sortDir=desc`  
**Then** list is sorted by updatedAt descending.

**When** `GET /api/orders?sortBy=createdAt&sortDir=asc`  
**Then** list is sorted by createdAt ascending.

### UC-API-12 List Orders (Date Filters)
**When** `GET /api/orders?updatedFrom=2026-02-01T00:00:00Z`  
**Then** only orders updated after or on that instant.

**When** `GET /api/orders?updatedTo=2026-02-10T23:59:59Z`  
**Then** only orders updated before or on that instant.

## Use Cases (Frontend)

### UC-UI-01 Register Order
**Given** orderId + customerId  
**When** click "Register"  
**Then** Order Snapshot shows created order  
**And** action banner shows "Created order"  
**And** action log includes the action.

### UC-UI-02 Track Order
**When** enter orderId and click "Track"  
**Then** Order Snapshot reflects the order  
**And** action banner shows "Tracked order".

### UC-UI-03 Update Status
**When** enter orderId + status + note and click "Update"  
**Then** Order Snapshot updates  
**And** action banner shows "Updated order".

### UC-UI-04 Action Filters
**When** filter by Order ID  
**Then** action log list is filtered accordingly.

**When** filter by Action Type  
**Then** action log list shows only matching actions.

### UC-UI-05 Action Export
**When** click "Export CSV"  
**Then** a file `order-actions.csv` is downloaded.

### UC-UI-06 All Orders Filter/Export
**When** fill filters and click "Fetch Orders"  
**Then** list displays matching orders.

**When** click "Export CSV"  
**Then** file `orders.csv` is downloaded.

**When** click "Export JSON"  
**Then** file `orders.json` is downloaded.

### UC-UI-07 UI Robustness
**When** IDs or notes are long  
**Then** layout does not overflow and content wraps correctly.

## Auth & Security

- All API requests require Basic Auth except:
  - `/swagger-ui.html`, `/v3/api-docs/**`, `/webjars/**`
  - `/actuator/health`

## Non-Functional

- CORS allowed origins: `http://localhost:5173`, `http://127.0.0.1:5173`
- API should respond within reasonable time for basic list/filter calls.


## Contrat complémentaire de la migration réactive

Les cas UC-API et UC-UI ci-dessus restent les critères de compatibilité. Les
règles suivantes précisent les ambiguïtés et les nouvelles garanties.

| Cas | Étant donné | Quand | Résultat observable |
| --- | --- | --- | --- |
| RX-01 | Deux créations du même identifiant | Les deux requêtes arrivent ensemble | Un seul 201, un 409 et un seul évènement CREATED en attente ou émis |
| RX-02 | Deux mises à jour ont lu le même statut | Elles enregistrent des transitions concurrentes | Une seule écriture pour ce statut initial, l’autre reçoit 409. Aucune entrée d’historique perdue |
| RX-03 | Une liste filtrée | Le client demande `application/x-ndjson` | Un objet JSON par ligne, même ordre et mêmes limites qu’en JSON. L’annulation remonte à la source |
| RX-04 | Une commande SHIPPED | Le job la voit strictement plus de sept jours après sa dernière modification | Un seul DELIVERED, y compris si plusieurs instances se chevauchent. À sept jours exactement, aucun changement |
| RX-05 | Le broker est indisponible | La commande est acceptée | Sa modification et son évènement sont persistés atomiquement. Le relais réessaie après expiration du bail et ne retire la tête qu’après accusé Kafka |
| RX-06 | Un client sans authentification | Il lit les sondes ou les métriques | Sondes HTTP publiques sans détails sensibles, métriques protégées |
| RX-07 | Un client envoie une borne invalide, une plage inversée, un statut inconnu ou un tri inconnu | Il lance la recherche | 400. Une commande introuvable produit 404, une transition interdite ou un doublon 409 |

- Une création nécessite deux identifiants non blancs de 128 caractères au
  maximum. L’identifiant de commande doit pouvoir être utilisé dans une URL
  et exclut les segments `.` et `..`, les caractères de contrôle ainsi que `/`, `\`, `?` et `#`. Une note de transition contient 1 à 1 000
  caractères et ne peut pas être uniquement composée d'espaces.
- `CREATED → PACKED → SHIPPED → DELIVERED` est le parcours nominal.
  `CANCELLED` reste accessible depuis CREATED et PACKED uniquement.
  Après livraison, seul un retour peut être ouvert. Les statuts CANCELLED,
  RETURNED et RETURN_DECLINED sont définitifs.
- Les filtres texte cherchent une sous-chaîne littérale sans tenir compte de la
  casse. Les bornes temporelles ISO 8601 sont inclusives. Le tri est limité à
  `updatedAt` ou `createdAt` puis `_id` dans le même sens. Une page négative
  devient 0, une taille non positive devient 50 et le plafond est 500.
- POST et PUT exigent JSON. Les réponses d’erreur métier suivent RFC 9457.
  L’API utilise HTTP Basic sous TLS en production. Une installation fournit
  explicitement les deux identifiants d’accès. Les seules origines du navigateur
  autorisées sont celles de la liste de configuration.
- Les évènements Kafka gardent les champs `orderId`, `customerId`, `status` et
  `updatedAt`. Le consommateur déduplique par `eventId` et peut contrôler
  `sequence` par commande. La livraison est au moins une fois.
- La démo statique sur Vercel utilise uniquement des données fictives dans le
  navigateur. Seul le mode connecté vérifie le système complet.

## Opérations de préparation, transport et retour

| Cas | Situation et action | Résultat attendu |
| --- | --- | --- |
| WF-01 | L’opérateur ouvre la console puis sélectionne une file | Les compteurs portent sur toute la base. La file remet les filtres à zéro, sélectionne l’étape voulue et affiche la première page, les plus anciennes modifications en tête |
| WF-02 | Dans la file CREATED, l’opérateur coche plusieurs lignes et confirme une note commune | Seules les commandes sélectionnées encore en CREATED passent à PACKED. L’écran indique les succès et les refus individuels puis recharge la file |
| WF-03 | Un lot contient un doublon, un identifiant invalide, plus de 25 commandes ou une note vide | HTTP 400 avant la première écriture. Un lot syntaxiquement valide renvoie une réponse par ID dans l’ordre demandé, y compris si certaines commandes sont absentes ou déjà préparées |
| WF-04 | Au moment de passer à SHIPPED, l’opérateur saisit un transporteur et une référence | La paire reste visible dans l’historique après livraison et retour. Elle est facultative pour les clients existants. Une paire incomplète ou transmise lors d’une autre transition est refusée |
| WF-05 | Le client demande un retour pour une commande DELIVERED | Avec un motif, la commande passe à RETURN_REQUESTED. Un opérateur peut ensuite constater sa réception (RETURNED) ou la refuser (RETURN_DECLINED) avec une note |
| WF-06 | Une demande est effectuée avant livraison ou une décision finale est répétée | HTTP 409. Aucun changement de commande ni message métier supplémentaire |

Les six opérations HTTP nécessitent une authentification. La synthèse utilise
`GET /api/orders/stats/by-status` et la préparation en lot
`POST /api/orders/batch/pack`. Chaque transition reste atomique par commande.
La consultation du transporteur et les remboursements externes sortent du
périmètre. La démo reproduit les règles dans l’onglet sans service distant.
