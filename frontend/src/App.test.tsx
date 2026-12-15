import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import App from "./App";
import { createHttpApi } from "./api/client";
import { createDemoApi } from "./api/demo";
import { toCsv } from "./export";

vi.mock("./api/client", () => ({ apiBase: "", createHttpApi: vi.fn() }));

afterEach(() => vi.clearAllMocks());

async function login() {
  const api = createDemoApi();
  vi.mocked(createHttpApi).mockReturnValue(api);
  const user = userEvent.setup();
  render(<App />);
  await user.type(screen.getByLabelText("Username"), "tester");
  await user.type(screen.getByLabelText("Password"), "temporary");
  await user.click(screen.getByText("Sign in"));
  await screen.findByText("Order Snapshot");
  return { api, user };
}

describe("Console", () => {
  it("valide les champs de création avant l'appel à l'API", async () => {
    const { user, api } = await login();
    const register = vi.spyOn(api, "registerOrder");
    await user.click(screen.getByText("Register Order"));
    const form = within(screen.getByRole("dialog"));
    await user.type(form.getByLabelText("Order ID"), "  ");
    await user.type(form.getByLabelText("Customer ID"), "test");
    await user.click(form.getByText("Register"));
    expect(await screen.findByRole("alert")).toHaveTextContent("Order ID and Customer ID are required.");
    expect(register).not.toHaveBeenCalled();
  });

  it("conserve la confirmation si la liste échoue après création", async () => {
    const { user, api } = await login();
    vi.spyOn(api, "listOrders").mockRejectedValueOnce(new Error("network"));
    await user.click(screen.getByText("Register Order"));
    const form = within(screen.getByRole("dialog"));
    await user.type(form.getByLabelText("Order ID"), "o-1001");
    await user.type(form.getByLabelText("Customer ID"), "c-1");
    await user.click(form.getByText("Register"));
    expect(screen.getByRole("status")).toHaveTextContent("Created order · o-1001");
    expect(screen.getByRole("alert")).toHaveTextContent("Order saved.");
    expect(within(screen.getByRole("region", { name: "Order Snapshot" })).getByText("o-1001")).toBeVisible();
  });

  it("actualise la fiche après une lecture suivant une modification", async () => {
    const { user, api } = await login();
    const update = vi.spyOn(api, "updateOrderStatus");
    await user.click(screen.getByText("Update Status"));
    expect(screen.getByLabelText("Status", { selector: "#update-status" })).toHaveValue("DELIVERED");
    await user.type(screen.getByLabelText("Note"), "   ");
    await user.click(screen.getByText("Update"));
    expect(screen.getByRole("alert")).toHaveTextContent("A note is required.");
    expect(update).not.toHaveBeenCalled();
    await user.type(screen.getByLabelText("Note"), "Signed");
    await user.click(screen.getByText("Update"));
    expect(update).toHaveBeenCalledWith("ORD-1048", { status: "DELIVERED", note: "Signed" });
    expect(screen.getByText("Signed")).toBeVisible();
    expect(screen.queryByText("Update Status")).toBeNull();

    await user.type(screen.getByLabelText("Track by Order ID"), "ORD-1046");
    await user.click(screen.getByText("Track"));
    const snapshot = within(screen.getByRole("region", { name: "Order Snapshot" }));
    expect(snapshot.getByText("ORD-1046")).toBeVisible();
    expect(snapshot.queryByText("Signed")).toBeNull();
  });

  it("applique les filtres à la page demandée", async () => {
    const { user, api } = await login();
    const list = vi.spyOn(api, "listOrders");
    await user.click(screen.getByText("Filters"));
    await user.type(screen.getByLabelText("Order ID"), "1045");
    await user.type(screen.getByLabelText("Customer ID"), "CUS-16");
    await user.selectOptions(screen.getByLabelText("Status"), "DELIVERED");
    await user.click(screen.getByText("Fetch Orders"));
    expect(list).toHaveBeenCalledWith(expect.objectContaining({
      orderId: "1045", customerId: "CUS-16", status: "DELIVERED",
      page: 0, size: 25, sortBy: "updatedAt", sortDir: "desc"
    }));
    expect(screen.getAllByRole("row")).toHaveLength(2);
  });

  it("signale le conflit si un collègue a déjà préparé une commande", async () => {
    const { user, api } = await login();
    await user.click(screen.getByText("To pack"));
    await user.click(screen.getByLabelText("Select page"));
    await api.packOrders(["ORD-1046"], "Other operator");
    await user.click(screen.getByText("Pack selected (2)"));
    await user.type(screen.getByLabelText("Note"), "Station 1");
    await user.click(screen.getByText("Confirm packing"));
    expect(screen.getByRole("status")).toHaveTextContent("Packed 1 of 2 orders.");
    expect(screen.getByRole("alert")).toHaveTextContent("ORD-1046 (status changed)");
    expect(screen.getByText("No orders on this page.")).toBeVisible();
    await user.click(screen.getByText("Action log"));
    const log = within(screen.getByRole("region", { name: "Action log" }));
    expect(log.getByText("ORD-1039")).toBeVisible();
    expect(log.queryByText("ORD-1046")).toBeNull();
  });

  it("laisse la liste accessible si le calcul des compteurs échoue", async () => {
    const { user, api } = await login();
    vi.spyOn(api, "countByStatus").mockRejectedValueOnce(new Error("network"));
    await user.click(screen.getByText("To pack"));
    expect(await screen.findByRole("button", { name: "To pack count unavailable" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByLabelText("Select ORD-1039")).toBeEnabled();
    await user.click(screen.getByText("Fetch Orders"));
    expect(await screen.findByRole("button", { name: "To pack 2" })).toBeVisible();
  });

  it("oublie l'identité et la fiche à la déconnexion", async () => {
    const { user } = await login();
    await user.click(screen.getByText("Sign out"));
    expect(screen.getByLabelText("Password")).toHaveValue("");
    expect(screen.queryByText("Order Snapshot")).toBeNull();
  });

  it("protège les cellules CSV, les guillemets et les retours à la ligne", () => {
    expect(toCsv([['A"B', "line\nbreak"], ["=1+1", " @cmd"]])).toBe(
      '"A""B","line\nbreak"\r\n"\'=1+1","\' @cmd"'
    );
  });
});
