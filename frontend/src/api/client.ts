import { validateOrderId, type OrderApi } from "../types";

export const apiBase = (import.meta.env.VITE_API_BASE_URL ?? "").replace(/\/+$/, "");

function orderPath(id: string) {
  validateOrderId(id);
  return "/api/orders/" + encodeURIComponent(id);
}

export function createHttpApi(username: string, password: string): OrderApi {
  if (username.includes(":")) throw new Error("The username cannot contain a colon.");

  // Une instance par connexion. Le secret reste dans la fermeture JS et sort
  // uniquement dans l'en-tête Authorization. Base64 ne remplace jamais HTTPS.
  const bytes = new TextEncoder().encode(username + ":" + password);
  const authorization = "Basic " + btoa(String.fromCharCode(...bytes));

  async function request<T>(path: string, method = "GET", payload?: unknown): Promise<T> {
    const response = await fetch(apiBase + path, {
      method,
      credentials: "omit",
      cache: "no-store",
      redirect: "error",
      signal: AbortSignal.timeout(15_000),
      headers: {
        Authorization: authorization,
        Accept: "application/json",
        ...(payload ? { "Content-Type": "application/json" } : {})
      },
      body: payload ? JSON.stringify(payload) : undefined
    });

    if (response.status === 401) throw new Error("401 Sign-in failed. Check your API credentials.");
    if (!response.ok) {
      // Spring renvoie ProblemDetail. Un proxy peut aussi envoyer du texte ou une page HTML.
      const error = await response.json().catch(() => null);
      throw new Error(response.status + " " + (error?.detail || response.statusText));
    }
    if (!response.headers.get("Content-Type")?.includes("application/json")) {
      throw new Error("Expected JSON from /api/orders. Check the API URL.");
    }
    return response.json();
  }

  return {
    countByStatus: () => request("/api/orders/stats/by-status"),
    packOrders: (orderIds, note) => request("/api/orders/batch/pack", "POST", { orderIds, note }),
    registerOrder(payload) {
      validateOrderId(payload.orderId);
      return request("/api/orders", "POST", payload);
    },
    getOrderById: (id) => request(orderPath(id)),
    updateOrderStatus: (id, payload) => request(orderPath(id) + "/status", "PUT", payload),
    listOrders(filters) {
      const search = new URLSearchParams();
      for (const [key, value] of Object.entries(filters)) {
        if (value !== undefined && value !== "") search.set(key, String(value));
      }
      return request("/api/orders" + (search.size ? "?" + search : ""));
    }
  };
}
