import { describe, expect, it } from "vitest";
import { createDemoApi } from "./demo";

const order = { orderId: "test-001", customerId: "customer-1" };

describe("Démo sans serveur", () => {
  it("isole les sessions et les copies renvoyées à l'interface", async () => {
    const api = createDemoApi();
    const created = await api.registerOrder(order);
    created.history.length = 0;
    await expect(api.getOrderById(order.orderId)).resolves.toMatchObject({
      status: "CREATED", history: [{ status: "CREATED" }]
    });
    await expect(createDemoApi().getOrderById(order.orderId)).rejects.toThrow("404");
    await expect(api.registerOrder(order)).rejects.toThrow("409");
  });

  it("préserve l'historique quand une étape est refusée", async () => {
    const api = createDemoApi();
    await api.registerOrder(order);
    await expect(api.updateOrderStatus(order.orderId, { status: "SHIPPED", note: "Early" }))
      .rejects.toThrow("409 Invalid transition");
    await expect(api.updateOrderStatus(order.orderId, { status: "PACKED", note: "  " }))
      .rejects.toThrow("400");
    const result = await api.updateOrderStatus(order.orderId, { status: "CANCELLED", note: "Refund" });
    expect(result.history).toMatchObject([{ status: "CREATED" }, { status: "CANCELLED", note: "Refund" }]);
    await expect(api.updateOrderStatus(order.orderId, { status: "PACKED", note: "Late" }))
      .rejects.toThrow("409");
  });

  it("refuse les identifiants incompatibles avec une URL de suivi", async () => {
    const api = createDemoApi();
    for (const orderId of ["", "  ", ".", "..", "a/b", "a\\b", "a?b", "a#b", "line\nbreak", "a".repeat(129)]) {
      await expect(api.registerOrder({ ...order, orderId })).rejects.toThrow("400");
    }
  });

  it("combine les filtres sans interpréter les identifiants comme des expressions régulières", async () => {
    const api = createDemoApi();
    const { updatedAt } = await api.registerOrder({ orderId: "A.+B", customerId: "CUS-X" });
    await api.registerOrder({ orderId: "AXXB", customerId: "CUS-X" });
    const filters = {
      orderId: "a.+", customerId: "us-x", updatedFrom: updatedAt, updatedTo: updatedAt
    };
    await expect(api.listOrders(filters)).resolves.toMatchObject([{ id: "A.+B" }]);
    await expect(api.listOrders({ ...filters, status: "PACKED" })).resolves.toEqual([]);
  });

  it("valide tout le lot puis isole les refus par commande", async () => {
    const api = createDemoApi();
    const id = "ORD-1046";
    for (const ids of [[], [id, id], [id, ".."], [id, ...Array.from({ length: 25 }, (_, i) => String(i))]]) {
      await expect(api.packOrders(ids, "Lot A")).rejects.toThrow("400");
    }
    await expect(api.packOrders([id], " ")).rejects.toThrow("400");
    await expect(api.countByStatus()).resolves.toMatchObject({ CREATED: 2, PACKED: 2, RETURNED: 0 });
    await expect(api.packOrders(["unknown", id, "ORD-1047"], "Lot A")).resolves.toEqual([
      { orderId: "unknown", outcome: "NOT_FOUND" },
      { orderId: id, outcome: "PACKED" },
      { orderId: "ORD-1047", outcome: "CONFLICT" }
    ]);
    await expect(api.packOrders([id], "Replay")).resolves.toEqual([{ orderId: id, outcome: "CONFLICT" }]);
    expect((await api.getOrderById(id)).history).toHaveLength(2);
    await expect(api.countByStatus()).resolves.toMatchObject({ CREATED: 1, PACKED: 3 });
  });

  it("réserve la référence à l’expédition et la conserve après un refus de retour", async () => {
    const api = createDemoApi();
    const id = "ORD-1047";
    const shipment = { carrier: "La Poste", trackingNumber: "000123" };
    await expect(api.updateOrderStatus(id, { status: "CANCELLED", note: "Stop", shipment })).rejects.toThrow("400");
    await expect(api.updateOrderStatus(id, {
      status: "SHIPPED", note: "Sent", shipment: { ...shipment, carrier: "  " }
    })).rejects.toThrow("400");
    await api.updateOrderStatus(id, { status: "SHIPPED", note: "Sent", shipment });
    await api.updateOrderStatus(id, { status: "DELIVERED", note: "Received" });
    await api.updateOrderStatus(id, { status: "RETURN_REQUESTED", note: "Damaged" });
    await api.updateOrderStatus(id, { status: "RETURN_DECLINED", note: "Past deadline" });
    await expect(api.updateOrderStatus(id, { status: "RETURNED", note: "Late" })).rejects.toThrow("409");
    const result = await api.getOrderById(id);
    expect(result.history.filter(event => event.shipment)).toMatchObject([{ status: "SHIPPED", shipment }]);
    expect(result.status).toBe("RETURN_DECLINED");
  });

  it("filtre et trie avant de paginer", async () => {
    const api = createDemoApi();
    const orders = await api.listOrders({});
    expect(orders[0]).toMatchObject({ id: "ORD-1048", status: "SHIPPED" });
    expect(orders[0].history.map(event => event.status)).toEqual(["CREATED", "PACKED", "SHIPPED"]);
    await expect(api.listOrders({ page: -1, size: 0 })).resolves.toEqual(orders);
    await expect(api.listOrders({ updatedFrom: orders[0].updatedAt, updatedTo: orders[1].updatedAt }))
      .rejects.toThrow("400");
    const second = await api.listOrders({ status: "SHIPPED", sortDir: "asc", size: 1, page: 1 });
    expect(second).toEqual([orders[0]]);
    const recent = await api.listOrders({ sortBy: "createdAt", size: 1 });
    expect(recent[0].id).toBe("ORD-1046");
  });
});
