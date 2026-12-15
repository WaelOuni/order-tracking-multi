# language: fr
Fonctionnalité: Suivi d'une commande
  Pour renseigner un client, je dois retrouver sa commande et son historique
  même si une tentative de mise à jour est refusée.

  @UC-API-01 @UC-API-03
  Scénario: Créer puis relire une commande
    Quand je crée la commande "o-1001" pour le client "c-2001"
    Alors le code HTTP est 201
    Et la commande "o-1001" du client "c-2001" est au statut "CREATED"
    Et les événements en attente pour "o-1001" sont "CREATED"
    Quand je consulte la commande "o-1001"
    Alors le code HTTP est 200
    Et la commande "o-1001" du client "c-2001" est au statut "CREATED"

  @UC-API-02
  Scénario: Une seconde création ne remplace jamais le client initial
    Soit la commande "o-1001" du client "c-2001"
    Quand je crée la commande "o-1001" pour le client "autre"
    Alors le code HTTP est 409
    Et le problème "Business rule violation" indique "Order already exists: o-1001"
    Et les événements en attente pour "o-1001" sont "CREATED"
    Quand je consulte la commande "o-1001"
    Alors le code HTTP est 200
    Et la commande "o-1001" du client "c-2001" est au statut "CREATED"

  @UC-API-04
  Scénario: Rechercher une commande inconnue
    Quand je consulte la commande "absente"
    Alors le code HTTP est 404
    Et le problème "Resource not found" indique "Order not found: absente"

  @UC-API-05
  Scénario: Emballer puis expédier le colis
    Soit la commande "o-2001" du client "c-3001"
    Quand je passe "o-2001" au statut "PACKED" avec la note "Colis fermé"
    Alors le code HTTP est 200
    Et la commande "o-2001" du client "c-3001" est au statut "PACKED"
    Et le dernier événement indique "PACKED" avec la note "Colis fermé"
    Quand je passe "o-2001" au statut "SHIPPED" avec la note "Remis au transporteur"
    Alors le code HTTP est 200
    Et le dernier événement indique "SHIPPED" avec la note "Remis au transporteur"
    Et les événements en attente pour "o-2001" sont "CREATED,PACKED,SHIPPED"

  @UC-API-06 @UC-API-07
  Plan du scénario: Un statut inconnu ou une transition interdite laisse la commande intacte
    Soit la commande "o-3001" du client "c-4001"
    Quand je passe "o-3001" au statut "<statut>" avec la note "Tentative"
    Alors le code HTTP est <code>
    Et les événements en attente pour "o-3001" sont "CREATED"
    Quand je consulte la commande "o-3001"
    Alors le code HTTP est 200
    Et la commande "o-3001" du client "c-4001" est au statut "CREATED"

    Exemples:
      | statut    | code |
      | UPDATED   | 400  |
      | DELIVERED | 409  |

  @UC-API-09
  Scénario: Afficher uniquement les commandes à expédier
    Soit la commande "o-4001" du client "c-5001"
    Et la commande "o-4002" du client "c-5002"
    Quand je passe "o-4001" au statut "PACKED" avec la note "Emballé"
    Alors le code HTTP est 200
    Quand je filtre les commandes par statut "PACKED"
    Alors le code HTTP est 200
    Et la liste contient seulement la commande "o-4001" du client "c-5001" au statut "PACKED"

  @auth
  Scénario: Préserver la confidentialité de la commande
    Soit la commande "o-5001" du client "c-6001"
    Quand je consulte la commande "o-5001" sans identifiants
    Alors le code HTTP est 401

  @WF-05 @WF-06
  Plan du scénario: Traiter un retour uniquement après la livraison
    Soit la commande "retour-1" du client "c-42"
    Quand je passe "retour-1" au statut "RETURN_REQUESTED" avec la note "Trop tôt"
    Alors le code HTTP est 409
    Quand je passe "retour-1" au statut "PACKED" avec la note "Prêt"
    Alors le code HTTP est 200
    Quand je passe "retour-1" au statut "SHIPPED" avec la note "En transit"
    Alors le code HTTP est 200
    Quand je passe "retour-1" au statut "DELIVERED" avec la note "Signé"
    Alors le code HTTP est 200
    Quand je passe "retour-1" au statut "RETURN_REQUESTED" avec la note "Taille incorrecte"
    Alors le code HTTP est 200
    Quand je passe "retour-1" au statut "<décision>" avec la note "<motif>"
    Alors le code HTTP est 200
    Et le dernier événement indique "<décision>" avec la note "<motif>"
    Quand je passe "retour-1" au statut "<décision>" avec la note "Doublon"
    Alors le code HTTP est 409
    Et les événements en attente pour "retour-1" sont "CREATED,PACKED,SHIPPED,DELIVERED,RETURN_REQUESTED,<décision>"

    Exemples:
      | décision        | motif                    |
      | RETURNED        | Reçu en entrepôt         |
      | RETURN_DECLINED | Produit non retournable  |
