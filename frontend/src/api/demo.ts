import { NEXT_STATUS, validateOrderId, type OrderApi, type OrderResponse, type OrderStatus } from "../types";

function create(id: string, customerId: string, at: string): OrderResponse {
  return {
    id, customerId, status: "CREATED", createdAt: at, updatedAt: at,
    history: [{ status: "CREATED", occurredAt: at, note: "Order created" }]
  };
}

function advance(order: OrderResponse, status: OrderStatus, note: string, at: string): OrderResponse {
  if (!NEXT_STATUS[order.status].includes(status)) {
    throw new Error(`409 Invalid transition from ${order.status} to ${status}`);
  }
  return {
    ...order, status, updatedAt: at,
    history: [...order.history, { status, occurredAt: at, note }]
  };
}

function sampleOrders() {
  const now = Date.now();
  const minutesAgo = (minutes: number) => new Date(now - minutes * 60_000).toISOString();
  const notes = {
    PACKED: "Packed at the warehouse",
    SHIPPED: "Handed to carrier",
    DELIVERED: "Received by customer",
    CANCELLED: "Cancelled by customer"
  };

  // Chaque scénario suit les mêmes transitions que les saisies de l'opérateur.
  function sample(id: string, customer: string, age: number, ...steps: Array<keyof typeof notes>) {
    const initial = create(id, customer, minutesAgo(age + steps.length * 60));
    return steps.reduce((order, status, index) =>
      advance(order, status, notes[status], minutesAgo(age + (steps.length - index - 1) * 60)),
      initial
    );
  }

  return [
    sample("ORD-1048", "CUS-24", 3, "PACKED", "SHIPPED"),
    sample("ORD-1047", "CUS-31", 18, "PACKED"),
    sample("ORD-1046", "CUS-08", 46),
    sample("ORD-1045", "CUS-16", 132, "PACKED", "SHIPPED", "DELIVERED"),
    sample("ORD-1044", "CUS-24", 267, "PACKED"),
    sample("ORD-1043", "CUS-42", 383, "CANCELLED"),
    sample("ORD-1042", "CUS-08", 923, "PACKED", "SHIPPED"),
    sample("ORD-1041", "CUS-11", 1475, "PACKED", "SHIPPED", "DELIVERED")
  ];
}

// Une instance par session. Les copies reproduisent l'isolation d'une réponse HTTP
// et empêchent un composant d'altérer accidentellement les données de la démo.
export function createDemoApi(): OrderApi {
  const orders = new Map(sampleOrders().map(order => [order.id, order]));

  function find(id: string) {
    validateOrderId(id);
    const order = orders.get(id);
    if (!order) throw new Error(`404 Order not found: ${id}`);
    return order;
  }

  return {
    async registerOrder({ orderId, customerId }) {
      validateOrderId(orderId);
      if (!customerId.trim() || customerId.length > 128) throw new Error("400 Invalid customer ID");
      if (orders.has(orderId)) throw new Error(`409 Order already exists: ${orderId}`);
      const order = create(orderId, customerId, new Date().toISOString());
      orders.set(orderId, order);
      return structuredClone(order);
    },

    async getOrderById(id) {
      return structuredClone(find(id));
    },

    async updateOrderStatus(id, { status, note }) {
      if (!note.trim() || note.length > 1000) throw new Error("400 Note must contain 1 to 1000 characters");
      const next = advance(find(id), status, note, new Date().toISOString());
      orders.set(id, next);
      return structuredClone(next);
    },

    async listOrders({
      orderId = "", customerId = "", status, updatedFrom, updatedTo,
      page = 0, size = 50, sortBy = "updatedAt", sortDir = "desc"
    }) {
      const from = updatedFrom ? Date.parse(updatedFrom) : -Infinity;
      const to = updatedTo ? Date.parse(updatedTo) : Infinity;
      if (Number.isNaN(from) || Number.isNaN(to) || from > to) {
        throw new Error("400 Invalid date range");
      }
      if (!["updatedAt", "createdAt"].includes(sortBy) || !["asc", "desc"].includes(sortDir)) {
        throw new Error("400 Invalid sort");
      }
      if (!Number.isInteger(page) || !Number.isInteger(size)) {
        throw new Error("400 Invalid page or size");
      }

      // Appliquer les bornes et le tri avant de découper la page, comme MongoDB.
      const matching = [...orders.values()].filter(order => {
        const updated = Date.parse(order.updatedAt);
        return order.id.toLowerCase().includes(orderId.toLowerCase())
          && order.customerId.toLowerCase().includes(customerId.toLowerCase())
          && (!status || order.status === status)
          && updated >= from && updated <= to;
      });
      const direction = sortDir === "asc" ? 1 : -1;
      matching.sort((a, b) => {
        const byDate = Date.parse(a[sortBy]) - Date.parse(b[sortBy]);
        const byId = a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
        return direction * (byDate || byId);
      });
      const limit = size <= 0 ? 50 : Math.min(size, 500);
      const offset = Math.max(page, 0) * limit;
      return structuredClone(matching.slice(offset, offset + limit));
    }
  };
}
