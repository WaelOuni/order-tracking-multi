# Order Tracking • du scénario métier à Kubernetes

[Essayer la démo Vercel](https://order-tracking-multi-demo.vercel.app) ·
[Suivre une commande du lot au retour](docs/workflows.md) ·
[Lire les spécifications](SPECS.md) · [Comprendre Reactor](docs/reactif.md) ·
[Lancer les tests](docs/tests.md) · [Déployer](docs/deploiement.md)

Une commande passe de `CREATED` à `PACKED`, puis `SHIPPED` et `DELIVERED`.
Dans la démo, sélectionner **ORD-1046**, cliquer sur **Update Status**, saisir
une note et valider. Observer l’historique puis filtrer sur **PACKED**.
Pour tester la préparation en lot, ouvrir **To pack** et cocher **Select page**.
Pour traiter un colis retourné, ouvrir **Return requests** et choisir **Resolve return**.
Le navigateur utilise dix commandes fictives. Recharger la page réinitialise
l’exercice. La version connectée ci-dessous utilise la vraie API Java.

## Lancer toute la pile

Utiliser Docker avec BuildKit, Compose v2 et Bash. À la racine du dépôt,
choisir les identifiants du compte local. Un mot de passe vide empêche le démarrage.

```bash
export APP_SECURITY_USER=api-user
read -rs -p 'Mot de passe local > ' APP_SECURITY_PASSWORD
echo
export APP_SECURITY_PASSWORD
docker compose up --build --wait --wait-timeout 180
```

Ouvrir [la console](http://127.0.0.1:8080/) et saisir ces deux valeurs.
[Swagger UI](http://127.0.0.1:8080/swagger-ui.html) expose les opérations.
Pour conserver les variables entre deux sessions, voir
[le modèle de configuration](.env.example). Pour les commandes shell
suivantes, garder les variables exportées dans le même terminal.

```bash
./scripts/smoke.sh       # avec curl et jq, crée deux commandes de test
docker compose ps
```

## Essayer la programmation réactive

Avec la pile démarrée, cette séquence fait une écriture, une transition
puis une lecture progressive. Le client reçoit un objet JSON par ligne.
Retirer l’en-tête Accept pour obtenir le tableau JSON habituel.

```bash
url=http://127.0.0.1:8080/api/orders
id="ORD-$(date +%s)"
# Pour ce terminal local de développement uniquement.
auth=(-u "$APP_SECURITY_USER:$APP_SECURITY_PASSWORD")
curl -fsS "${auth[@]}" "$url" -H 'Content-Type: application/json' \
  -d "{\"orderId\":\"$id\",\"customerId\":\"CUS-77\"}"
curl -fsS "${auth[@]}" -X PUT "$url/$id/status" -H 'Content-Type: application/json' \
  -d '{"status":"PACKED","note":"Emballage vérifié"}'
curl -fsSN "${auth[@]}" -H 'Accept: application/x-ndjson' "$url?status=PACKED&size=10"
```

La commande est enregistrée avec son évènement en une seule écriture MongoDB.
Un relais attend l’accusé Kafka avant de retirer cet évènement. Un autre
traitement clôture les expéditions âgées de plus de sept jours.
À la fin de l’exercice, `docker compose down` arrête la pile et conserve les volumes.

```mermaid
flowchart LR
    UI[Console React] -->|HTTP Basic + JSON| API[Spring WebFlux]
    CLI[curl] -->|NDJSON| API
    API --> Service[Cas d’usage Reactor]
    Job[Clôture planifiée] --> Service
    Service -->|Pilote réactif| DB[(MongoDB)]
    DB -->|Évènement réservé| Relay[Relais outbox]
    Relay -->|Clé orderId| Kafka[Kafka]
    Relay -->|Après accusé| DB
```

## Parcours de révision

| Étape | Lecture et exercice |
| --- | --- |
| 1. Formaliser | [SPECS.md](SPECS.md) puis [scénarios Gherkin en français](src/test/resources/features/order_tracking.feature). Prédire les réponses 400, 404 et 409 |
| 2. Modéliser | [Transitions du domaine](src/main/java/com/example/ordertracking/domain/model/OrderStatusTransitions.java) et [états de la console](frontend/docs/DOMAIN.md). Expliquer pourquoi le statut peut servir de verrou |
| 3. Composer les flux | [Guide WebFlux, Reactor, Mongo et Kafka](docs/reactif.md). Suivre une souscription et une annulation |
| 4. Tester | [Stratégie de test et correspondance avec les spécifications](docs/tests.md), [tests de charge](docs/performance.md) et [client React](frontend/docs/TECHNICAL.md) |
| 5. Migrer | [Versions, configuration, index et compatibilité](docs/migration.md). Lire ce guide avant de réutiliser des données existantes |
| 6. Exploiter | [Docker, CI, Kubernetes, observabilité et retour arrière](docs/deploiement.md) et [Vercel Hobby](frontend/README.md) |

## Développer et vérifier

Pour le serveur, installer un JDK 25 LTS et `unzip` sous Linux. Le wrapper
fournit Maven 3.10.3. Pour la console, utiliser Node 24 LTS ≥ 24.15 et npm.
La [CI](.github/workflows/ci.yml) teste les deux modes de la console et les
manifestes avant de lancer les parcours sur l’image Docker.

```bash
./mvnw test                    # suite rapide sans Docker
./mvnw -Pit verify             # ajoute les intégrations Testcontainers avec Docker
cd frontend
npm ci
npm run lint
npm run build
npx playwright install chromium
npm test
```

Pour itérer sans reconstruire l’image, démarrer uniquement les dépendances
avec `docker compose up --wait mongo kafka`, puis lancer
`KAFKA_SECURITY_PROTOCOL=PLAINTEXT ./mvnw spring-boot:run`. Dans un deuxième
terminal, `cd frontend && npm run dev` démarre Vite sur le port 5173.
Sous Windows, le [script PowerShell](scripts/run.ps1) lit le fichier `.env`
et utilise `mvnw.cmd`.

## Périmètre du déploiement

La démo statique est publiée sur Vercel Hobby pour un usage personnel.
Le déploiement Kubernetes attend une image référencée par digest, un cluster,
une base MongoDB et un broker Kafka configurés. Les manifestes créent un
Service privé. L’exposition HTTPS, les sauvegardes et l’identité des utilisateurs
relèvent de l’environnement cible. Le compte Basic partagé sert à l’atelier.
Pour un usage multi-utilisateur, prévoir des identités individuelles et des
autorisations par commande avant d’ouvrir l’API.
