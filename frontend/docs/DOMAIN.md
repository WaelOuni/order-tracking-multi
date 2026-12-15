# Lire une commande et son historique

Prendre `ORD-1046` dans la [démo](https://order-tracking-multi-demo.vercel.app).
Cette commande a déjà été créée. Son identifiant reste stable et son client
est `CUS-08`. Cliquer sur **Update Status**, choisir `PACKED`, saisir
« Emballage vérifié » puis valider. La fiche conserve la création et ajoute
l'emballage en haut de la chronologie. Un rechargement réinitialise la démo.

| Statut actuel | Choix proposés | Raison |
| --- | --- | --- |
| CREATED | PACKED, CANCELLED | La préparation a commencé ou la commande a été annulée |
| PACKED | SHIPPED, CANCELLED | Le colis est prêt pour le transporteur |
| SHIPPED | DELIVERED | Le transporteur a pris le colis en charge |
| DELIVERED | RETURN_REQUESTED | Le client a demandé un retour |
| RETURN_REQUESTED | RETURNED, RETURN_DECLINED | L’opérateur réceptionne le colis ou refuse la demande |
| RETURNED, RETURN_DECLINED, CANCELLED | Aucun | L'historique est clos |

Le [parcours guidé](../../docs/workflows.md) montre comment enregistrer le
transporteur et retrouver sa référence après une demande de retour.

En mode connecté, le [domaine Java](../../src/main/java/com/example/ordertracking/domain/model/OrderStatusTransitions.java)
décide des transitions. La table `NEXT_STATUS` de [types.ts](../src/types.ts)
aide l'utilisateur à choisir. Si deux opérateurs ouvrent la même commande,
l'affichage du second peut être périmé. Après un conflit HTTP 409, relire la
fiche avant toute nouvelle décision. Le traitement automatique de l'API
peut aussi marquer comme livrée une commande expédiée depuis plus de sept jours.

## Trois traces à distinguer

- **Tracking history** provient de la commande. Chaque changement conserve son
  statut, sa date et la note. Lire la fiche ne modifie aucun de ces champs.
- **Action log** liste les actions réussies de cette session, lectures incluses.
  Son filtre et son CSV concernent le journal visible. Il disparaît à la
  déconnexion ou au rechargement.
- Le message **Kafka** prévient d'autres systèmes d'une écriture réelle.
  Le serveur en est responsable. La démo ne communique avec aucun broker.

**Export CSV** et **Export JSON** dans la vue des commandes portent sur la
page chargée. Le JSON inclut l'historique. Le CSV reprend les champs de la
ligne, le transporteur et le numéro de suivi. Les critères avancés et la pagination s'appliquent côté API en mode
connecté. Une page de 25 éléments peut être suivie d'une page vide si le
total est exactement un multiple de 25.
