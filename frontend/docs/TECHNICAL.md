# De la saisie React à WebFlux

La console utilise React 19, TypeScript 6 et Vite 8. Pour retrouver les
versions exactes, consulter [le verrou npm](../package-lock.json).
[Le guide d'exécution](../README.md) détaille les modes démo et connecté.

## Suivre une écriture dans le code

1. [App.tsx](../src/App.tsx) construit une session autour de l'interface
   `OrderApi`. En mode connecté la première lecture remplit le tableau et
   valide les identifiants. En démo une instance locale contient dix commandes.
2. [OrderDialog.tsx](../src/OrderDialog.tsx) utilise un dialogue HTML natif.
   Les valeurs sont lues à la soumission par `FormData`. Les contrôles
   évitent les saisies vides et limitent les tailles. Le serveur répète la
   validation car un client HTTP peut envoyer sa propre requête.
3. [client.ts](../src/api/client.ts) encode le segment d'URL et produit des
   promesses. Le navigateur envoie explicitement l'en-tête Basic, refuse les
   redirections et interrompt l'attente après 15 secondes. Si la connexion
   est coupée après l'écriture Mongo, l'utilisateur doit vérifier le résultat
   par lecture avant de rejouer une opération.
4. `Workspace.save` enregistre le succès avant la relecture. Une liste qui ne
   se rafraîchit pas déclenche donc un avertissement distinct. `busy` protège
   des doubles clics. L'API gère la concurrence entre plusieurs sessions.
5. [Orders.tsx](../src/Orders.tsx) conserve les dates API en ISO 8601. Le
   formulaire convertit l'heure locale en instant UTC. Les badges et la
   chronologie sont dérivés du dernier instantané reçu. L'affichage inverse
   une copie de l'historique pour conserver son ordre d'origine.

La console utilise le tableau JSON paginé pour traiter une page entière.
L'API propose aussi [un flux NDJSON](../../docs/reactif.md). Avec un client
de flux, il faut conserver les fragments incomplets jusqu'au prochain saut
de ligne. Une lecture réseau peut couper un objet en deux.

[Queues.tsx](../src/Queues.tsx) relit les totaux après le chargement de chaque
page. La fonction de nettoyage du `useEffect` empêche une réponse tardive
de remplacer une synthèse plus récente. Si l’agrégation échoue, les boutons
restent actifs et indiquent un tiret. Un changement de file remet également
à zéro les champs du formulaire et les cases de sélection.

## Deux adaptateurs derrière le même contrat

[demo.ts](../src/api/demo.ts) reproduit les six opérations en mémoire.
`structuredClone` empêche un composant de modifier le stockage via le
résultat d'une lecture. Le mode connecté laisse le serveur gérer MongoDB,
Kafka, l'authentification et le passage automatique à DELIVERED.

HTTP Basic encode des valeurs réversibles. Utiliser uniquement une origine
HTTPS de confiance hors développement local. Les identifiants restent dans
la session JavaScript et ne doivent jamais être compilés par Vite.
[export.ts](../src/export.ts) double les guillemets CSV et préfixe les cellules
qui pourraient être interprétées comme des formules par un tableur.

Pour vérifier un changement, commencer par les tests Vitest du client et
des composants, poursuivre avec les tests Playwright simulés et finir par
`npm run test:live` sur l'image Docker. Ce dernier parcours traverse la page
de connexion, le vrai filtre de sécurité, MongoDB et la relecture de la note.
