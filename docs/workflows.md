# Préparer un lot, suivre un colis et traiter son retour

[Ouvrir la démo](https://order-tracking-multi-demo.vercel.app) ·
[Lire les critères WF-01 à WF-06](../SPECS.md) · [Retrouver les tests](tests.md)

La démo démarre avec dix commandes dans l’onglet. Recharger la page
réinitialise les données. Le parcours suivant part de cet état et prend
environ trois minutes. Utiliser uniquement des valeurs fictives.

## 1. Traiter les commandes les plus anciennes

Cliquer sur **To pack**. La file affiche d’abord `ORD-1039`, puis `ORD-1046`.
Chaque file efface les filtres précédents et affiche jusqu’à 25 éléments
triés par date de dernière modification croissante. **Total orders** revient
à toutes les commandes, les plus récemment modifiées en tête.

| Bouton | Périmètre | Au départ |
| --- | --- | --- |
| Total orders | Tous les statuts, y compris les commandes déjà livrées ou annulées | 10 |
| To pack | CREATED | 2 |
| To ship | PACKED | 2 |
| In transit | SHIPPED | 2 |
| Return requests | RETURN_REQUESTED | 1 |

Les compteurs sont globaux. Modifier la taille de page ou filtrer sur un
client ne change donc pas les volumes affichés. **Fetch Orders** actualise
la liste et relance le calcul. En mode connecté, MongoDB groupe les commandes
par statut. Le service complète les statuts absents avec zéro. La liste et
les compteurs sont deux lectures indépendantes. Une autre écriture peut
s’intercaler entre elles. Si le calcul échoue, un tiret indique une valeur
inconnue et les files restent accessibles.

## 2. Confirmer un lot

1. Dans **To pack**, cocher **Select page** puis **Pack selected (2)**.
2. Relire les deux références. Dans **Note**, saisir « Poste A, vérification du lot 42 ».
3. Cliquer sur **Confirm packing**. La file de préparation passe à 0, celle d’expédition à 4.
4. Dans **To ship**, sélectionner `ORD-1046`. La note figure dans son historique. Dans **Action log**, chaque succès possède sa propre ligne.

La sélection reste limitée à la page chargée et disparaît au prochain
chargement. Une page de plus de 25 éléments propose les 25 premiers.
Pour choisir un autre sous-ensemble, cocher individuellement les lignes.

## 3. Expédier et livrer

Sur la fiche de `ORD-1046`, ouvrir **Update Status** et choisir `SHIPPED`.
Renseigner « Colissimo », « 0012AB » et la note « Remis au transporteur ».
Valider. L’icône de copie place le numéro dans le presse-papiers lorsque
le navigateur l’autorise. Le CSV de la page inclut les deux champs.
Le JSON conserve aussi l’historique complet.

Le numéro reste une chaîne de caractères pour conserver les zéros initiaux.
Le transporteur accepte 80 caractères et le numéro 100. Les deux champs sont
facultatifs ensemble. Une paire incomplète ou fournie à une autre étape
produit une erreur 400. La référence appartient à l’évènement `SHIPPED`.
La fiche la relit depuis cet évènement, y compris après un retour.

Confirmer ensuite `DELIVERED` avec la note « Remis contre signature ».
La saisie ne commande aucune prestation auprès d’un transporteur. En mode
connecté, le traitement automatique existant peut également marquer comme
livrée une commande expédiée depuis strictement plus de sept jours.

## 4. Réceptionner ou refuser un retour

1. Depuis la commande livrée, choisir **Request return**. Saisir « Taille trop grande ».
2. Ouvrir **Return requests**. Deux dossiers attendent maintenant une décision. L’exemple initial `ORD-1040` permet d’essayer l’autre issue.
3. Choisir `ORD-1046`, puis **Resolve return** et `RETURNED` une fois le colis reçu. Saisir « Réception et contrôle effectués ».
4. Pour `ORD-1040`, essayer `RETURN_DECLINED` avec un motif de refus. Vérifier la file vide puis rechercher les deux identifiants avec **Track**.

Le choix métier retenu autorise une seule demande par commande livrée.
La réception physique et le refus sont définitifs. Aucun mouvement financier
n’est déclenché. La note obligatoire décrit le motif ou le contrôle effectué.
Éviter d’y inscrire des données sensibles.

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PACKED
    CREATED --> CANCELLED
    PACKED --> CANCELLED
    PACKED --> SHIPPED
    SHIPPED --> DELIVERED
    DELIVERED --> RETURN_REQUESTED
    RETURN_REQUESTED --> RETURNED
    RETURN_REQUESTED --> RETURN_DECLINED
    CANCELLED --> [*]
    RETURNED --> [*]
    RETURN_DECLINED --> [*]
```

## 5. Rejouer le parcours sur l’API locale

Lancer [la pile Docker](../README.md) et utiliser le même terminal Bash.
Les commandes suivantes demandent `curl` et `jq`. Elles créent une vraie commande
de test sur l’instance locale et laissent son historique en base.

```bash
url=http://127.0.0.1:8080/api/orders
id="atelier-$(date +%s)-$RANDOM"

# Fournir l’en-tête à curl sur son entrée standard, hors des arguments du processus.
appeler_api() {
  printf 'Authorization: Basic %s\n' "$(printf '%s:%s' "$APP_SECURITY_USER" "$APP_SECURITY_PASSWORD" | base64 | tr -d '\n')" |
    curl -fsS -H @- -H 'Content-Type: application/json' "$@"
}

appeler_api -X POST "$url" -d "$(jq -nc --arg id "$id" '{orderId:$id,customerId:"demo"}')"
appeler_api -X POST "$url/batch/pack" \
  -d "$(jq -nc --arg id "$id" '{orderIds:[$id,($id+"-absent")],note:"Lot 42"}')" | jq
appeler_api -X PUT "$url/$id/status" \
  -d '{"status":"SHIPPED","note":"Remis","shipment":{"carrier":"Colissimo","trackingNumber":"0012AB"}}'
appeler_api -X PUT "$url/$id/status" -d '{"status":"DELIVERED","note":"Signature"}'
appeler_api -X PUT "$url/$id/status" -d '{"status":"RETURN_REQUESTED","note":"Taille"}'
appeler_api -X PUT "$url/$id/status" -d '{"status":"RETURNED","note":"Contrôle effectué"}'
appeler_api "$url/$id" | jq '.history[] | {status, note, shipment}'
appeler_api "$url/stats/by-status" | jq
```

Le lot contient volontairement un identifiant inconnu. La réponse HTTP 200
indique que le serveur a terminé le traitement. Lire chaque champ `outcome`.

| Résultat | Conséquence | Action conseillée |
| --- | --- | --- |
| PACKED | Une transition et un évènement à publier | Passer à l’expédition |
| NOT_FOUND | Identifiant absent | Relire la référence |
| CONFLICT | L’état actuel interdit la préparation ou a changé pendant l’écriture | Recharger la fiche et vérifier le travail déjà effectué |

## 6. Comprendre les garanties de Reactor

[PackOrdersRequest](../src/main/java/com/example/ordertracking/adapter/in/rest/dto/PackOrdersRequest.java)
valide avant la première écriture les 1 à 25 identifiants distincts et la note
commune de 1 à 1 000 caractères. Une erreur de forme refuse tout le lot.

Dans [OrderTrackingService](../src/main/java/com/example/ordertracking/application/service/OrderTrackingService.java),
`Flux.fromIterable` émet les références. `flatMapSequential(..., 4)`
garde au plus quatre traitements actifs par requête et rend les réponses
dans l’ordre de sélection. Si le deuxième colis termine avant le premier,
son résultat attend le premier. Cette garantie concerne la réponse HTTP.
Les écritures de commandes distinctes peuvent se terminer dans un autre ordre.

Chaque élément utilise la même transition qu’une mise à jour individuelle.
Les deux refus métier sont convertis en résultats dans le flux interne.
Une panne technique remonte au contrôleur. `collectList()` attend la fin
du flux borné avant d’envoyer le tableau JSON. Les écritures déjà réussies
restent enregistrées. Après une coupure, relire les commandes concernées
avant toute nouvelle tentative. La console ne renvoie jamais le lot automatiquement.

MongoDB compare le statut attendu et ajoute dans la même écriture la ligne
d’historique et le message de l’[outbox](reactif.md). Deux opérateurs
ne peuvent donc pas préparer deux fois le même colis. Kafka reçoit le
statut et la séquence. Le numéro de suivi et les notes restent dans MongoDB.
Avant de déployer ces statuts sur une base partagée, lire les
[précautions de migration](migration.md).
