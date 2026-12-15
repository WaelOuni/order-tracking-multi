export const STATUS_OPTIONS = ["CREATED", "PACKED", "SHIPPED", "DELIVERED", "CANCELLED",
  "RETURN_REQUESTED", "RETURNED", "RETURN_DECLINED"] as const;
export type OrderStatus = (typeof STATUS_OPTIONS)[number];

// Indications pour le formulaire. L'API vérifie à nouveau la transition à l'écriture.
export const NEXT_STATUS: Record<OrderStatus, OrderStatus[]> = {
  CREATED: ["PACKED", "CANCELLED"],
  PACKED: ["SHIPPED", "CANCELLED"],
  SHIPPED: ["DELIVERED"],
  DELIVERED: ["RETURN_REQUESTED"],
  RETURN_REQUESTED: ["RETURNED", "RETURN_DECLINED"],
  RETURNED: [],
  RETURN_DECLINED: [],
  CANCELLED: []
};

export type Shipment = { carrier: string; trackingNumber: string };
export type StatusCounts = Record<OrderStatus, number>;
export const PACK_LIMIT = 25;
export type PackResult = { orderId: string; outcome: "PACKED" | "NOT_FOUND" | "CONFLICT" };

export type TrackingEvent = {
  shipment?: Shipment | null;
  status: OrderStatus;
  occurredAt: string;
  note?: string | null;
};

export type OrderResponse = {
  id: string;
  customerId: string;
  status: OrderStatus;
  createdAt: string;
  updatedAt: string;
  history: TrackingEvent[];
};

export type RegisterOrderRequest = {
  orderId: string;
  customerId: string;
};

export type UpdateOrderStatusRequest = {
  status: OrderStatus;
  note: string;
  shipment?: Shipment;
};

export type OrderFilters = {
  orderId?: string;
  customerId?: string;
  status?: OrderStatus;
  updatedFrom?: string;
  updatedTo?: string;
  page?: number;
  size?: number;
  sortBy?: "createdAt" | "updatedAt";
  sortDir?: "asc" | "desc";
};

// La console dépend du contrat des six opérations, indépendamment du transport.
export interface OrderApi {
  countByStatus(): Promise<StatusCounts>;
  packOrders(orderIds: string[], note: string): Promise<PackResult[]>;
  registerOrder(payload: RegisterOrderRequest): Promise<OrderResponse>;
  getOrderById(orderId: string): Promise<OrderResponse>;
  updateOrderStatus(orderId: string, payload: UpdateOrderStatusRequest): Promise<OrderResponse>;
  listOrders(filters: OrderFilters): Promise<OrderResponse[]>;
}

export type ActionEntry = {
  label: "Created order" | "Tracked order" | "Updated order";
  orderId: string;
  status: OrderStatus;
  timestamp: string;
};

// Les segments "." et ".." sont normalisés par le navigateur, même encodés en %2E.
// La même règle s'applique à la démo, à la création et à la lecture par identifiant.
export function validateOrderId(id: string) {
  if (!id.trim() || id.length > 128 || /[/\\?#\p{Cc}]/u.test(id) || id === "." || id === "..") {
    throw new Error("400 Invalid order ID");
  }
}
