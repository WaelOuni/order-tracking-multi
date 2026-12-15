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
