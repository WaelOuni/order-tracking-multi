// Exécuter dans mongosh sur la base de l'application, avec un compte habilité.
// Les deux premiers index servent également pour le sens de tri inverse.
db.orders.createIndex({ updatedAt: -1, _id: -1 }, { name: "orders_updated" })
db.orders.createIndex({ createdAt: -1, _id: -1 }, { name: "orders_created" })
db.orders.createIndex({ status: 1, updatedAt: -1, _id: -1 }, { name: "orders_status_updated" })

// Une file vidée ne doit plus alourdir la recherche des évènements à livrer.
db.orders.createIndex(
  { nextAttemptAt: 1, _id: 1 },
  { name: "orders_outbox_due", partialFilterExpression: { "outbox.0": { $exists: true } } }
)
