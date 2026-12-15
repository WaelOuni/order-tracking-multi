import { expect, test, type Page } from "@playwright/test";

const order = {
  id: "o-1001",
  customerId: "c-2001",
  status: "CREATED",
  createdAt: "2026-04-29T10:00:00.000Z",
  updatedAt: "2026-04-29T10:00:00.000Z",
  history: [{ status: "CREATED", occurredAt: "2026-04-29T10:00:00.000Z", note: "Registered" }]
};

async function signIn(page: Page) {
  await page.route("**/api/orders/stats/by-status", route => route.fulfill({ json: {
    CREATED: 0, PACKED: 0, SHIPPED: 0, DELIVERED: 0, CANCELLED: 0,
    RETURN_REQUESTED: 0, RETURNED: 0, RETURN_DECLINED: 0
  } }));
  await page.goto("/");
  await page.getByLabel("Username").fill("operator");
  await page.getByLabel("Password").fill("temporary");
  await page.getByRole("button", { name: "Sign in" }).click();
}

test("refuses invalid credentials, authenticates explicit requests and signs out", async ({ page }) => {
  let wrongPassword = true;
  await page.route("**/api/orders?*", async route => {
    const auth = route.request().headers().authorization;
    if (wrongPassword || auth !== "Basic " + btoa("operator:temporary")) {
      return route.fulfill({ status: 401 });
    }
    await route.fulfill({ json: [] });
  });
  await signIn(page);
  await expect(page.getByRole("alert")).toContainText("401");
  wrongPassword = false;
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("All Orders")).toBeVisible();
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toContain("temporary");
  await page.getByText("Sign out").click();
  await expect(page.getByLabel("Password")).toHaveValue("");
});

test("UC-UI-01/02/03 creates, tracks and updates the same order via HTTP", async ({ page }) => {
  let saved: typeof order | null = null;
  await page.route("**/api/orders**", async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    expect(request.headers().authorization).toBe("Basic " + btoa("operator:temporary"));
    if (request.method() === "POST") {
      expect(request.postDataJSON()).toEqual({ orderId: order.id, customerId: order.customerId });
      saved = order;
      return route.fulfill({ status: 201, json: saved });
    }
    if (request.method() === "PUT") {
      expect(path).toBe("/api/orders/o-1001/status");
      expect(request.postDataJSON()).toEqual({ status: "PACKED", note: "Warehouse 1" });
      saved = {
        ...order, status: "PACKED",
        history: [...order.history, { status: "PACKED", occurredAt: "2026-04-29T11:00:00Z", note: "Warehouse 1" }]
      };
      return route.fulfill({ json: saved });
    }
    if (path === "/api/orders") return route.fulfill({ json: saved ? [saved] : [] });
    expect(path).toBe("/api/orders/o-1001");
    return route.fulfill({ json: saved });
  });

  await signIn(page);
  await page.getByText("Register Order").click();
  await page.locator("#register-order-id").fill(order.id);
  await page.locator("#register-customer-id").fill(order.customerId);
  await page.getByRole("button", { name: "Register", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Created order");
  await page.getByLabel("Track by Order ID").fill(order.id);
  await page.getByRole("button", { name: "Track", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Tracked order");
  await expect(page.getByText("Registered")).toBeVisible();
  await page.getByText("Update Status").click();
  await page.getByLabel("Note").fill("Warehouse 1");
  await page.getByRole("button", { name: "Update", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Updated order · o-1001 · PACKED");
  await expect(page.getByText("Warehouse 1")).toBeVisible();
});

test("UC-UI-06 sends the requested filters", async ({ page }) => {
  await page.route("**/api/orders?*", async route => {
    const params = new URL(route.request().url()).searchParams;
    if (!params.has("status")) return route.fulfill({ json: [] });
    expect(params.get("orderId")).toBe("o-1001");
    expect(params.get("customerId")).toBe("c-2001");
    expect(params.get("status")).toBe("DELIVERED");
    return route.fulfill({ json: [{ ...order, status: "DELIVERED" }] });
  });
  await signIn(page);
  await page.getByText("Filters", { exact: true }).click();
  await page.locator("#list-order-id").fill(order.id);
  await page.getByLabel("Customer ID").fill(order.customerId);
  await page.getByLabel("Status", { exact: true }).selectOption("DELIVERED");
  await page.getByText("Fetch Orders").click();
  await expect(page.getByRole("table")).toContainText("DELIVERED");
  await expect(page.getByRole("table")).toContainText(order.customerId);
});
