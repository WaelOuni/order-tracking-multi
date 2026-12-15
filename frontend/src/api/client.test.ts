import { afterEach, describe, expect, it, vi } from "vitest";
import { apiBase, createHttpApi } from "./client";

const fetchMock = vi.fn();
const api = createHttpApi("opérateur", "temporary");
const auth = "Basic " + btoa("op\xc3\xa9rateur:temporary");

afterEach(() => {
  vi.unstubAllGlobals();
  fetchMock.mockReset();
});

describe("Client HTTP", () => {
  it("envoie les identifiants saisis et le JSON uniquement à l'API", async () => {
    const payload = { orderId: "o-1001", customerId: "c-2001" };
    fetchMock.mockResolvedValueOnce(Response.json({ id: "o-1001", status: "CREATED" }, { status: 201 }));
    vi.stubGlobal("fetch", fetchMock);
    await expect(api.registerOrder(payload)).resolves.toMatchObject({ status: "CREATED" });
    expect(fetchMock).toHaveBeenCalledWith(apiBase + "/api/orders", expect.objectContaining({
      method: "POST",
      credentials: "omit",
      cache: "no-store",
      redirect: "error",
      headers: expect.objectContaining({ "Content-Type": "application/json", Authorization: auth }),
      body: JSON.stringify(payload)
    }));
  });

  it("encode les caractères spéciaux sans autoriser une sortie du chemin", async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ id: "50% A" }));
    vi.stubGlobal("fetch", fetchMock);
    await api.getOrderById("50% A");
    expect(fetchMock).toHaveBeenCalledWith(apiBase + "/api/orders/50%25%20A", expect.objectContaining({
      method: "GET", headers: expect.objectContaining({ Authorization: auth })
    }));
    expect(() => api.getOrderById("..")).toThrow("Invalid order ID");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("met à jour le statut avec une note", async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ id: "o-1001", status: "PACKED" }));
    vi.stubGlobal("fetch", fetchMock);
    await api.updateOrderStatus("o-1001", { status: "PACKED", note: "Warehouse" });
    expect(fetchMock).toHaveBeenCalledWith(apiBase + "/api/orders/o-1001/status", expect.objectContaining({
      method: "PUT", body: JSON.stringify({ status: "PACKED", note: "Warehouse" })
    }));
  });

  it("sérialise les filtres et conserve la page zéro", async () => {
    fetchMock.mockResolvedValueOnce(Response.json([]));
    vi.stubGlobal("fetch", fetchMock);
    await api.listOrders({
      orderId: "o-1", customerId: "c-2", status: "DELIVERED", updatedFrom: "2026-04-01T00:00:00Z",
      updatedTo: "2026-04-02T00:00:00Z", page: 0, size: 50, sortBy: "createdAt", sortDir: "asc"
    });
    expect(fetchMock.mock.calls[0][0]).toBe(
      apiBase + "/api/orders?orderId=o-1&customerId=c-2&status=DELIVERED&updatedFrom=2026-04-01T00%3A00%3A00Z" +
      "&updatedTo=2026-04-02T00%3A00%3A00Z&page=0&size=50&sortBy=createdAt&sortDir=asc"
    );
  });

  it("affiche le détail d'un problème RFC 9457", async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ detail: "Invalid transition" }, { status: 409 }));
    vi.stubGlobal("fetch", fetchMock);
    await expect(api.getOrderById("missing")).rejects.toThrow("409 Invalid transition");
  });

  it("signale le cas d'un hébergeur renvoyant index.html au lieu du JSON", async () => {
    fetchMock.mockResolvedValueOnce(new Response("<html></html>"));
    vi.stubGlobal("fetch", fetchMock);
    await expect(api.listOrders({})).rejects.toThrow("Check the API URL");
  });
});
