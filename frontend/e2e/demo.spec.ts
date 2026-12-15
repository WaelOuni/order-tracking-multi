import { readFile } from "node:fs/promises";
import { expect, test, type Page } from "@playwright/test";

async function download(page: Page, filename: string) {
  const started = page.waitForEvent("download");
  await page.getByRole("button", { name: filename.endsWith(".json") ? "Export JSON" : "Export CSV" }).click();
  const file = await started;
  expect(file.suggestedFilename()).toBe(filename);
  return readFile(await file.path(), "utf8");
}

test("UC-UI-04/05/06 filters and exports local data without an API", async ({ page }) => {
  const apiRequests: string[] = [];
  page.on("request", request => {
    if (new URL(request.url()).pathname.startsWith("/api/")) apiRequests.push(request.url());
  });
  await page.goto("/");
  await expect(page.getByText("Demo · Local data")).toBeVisible();
  await page.getByText("ORD-1046").click();
  await page.getByText("Update Status").click();
  await page.getByLabel("Note").fill("Warehouse 1");
  await page.getByRole("button", { name: "Update", exact: true }).click();
  await expect(page.getByText("Warehouse 1")).toBeVisible();
  await page.getByText("ORD-1042").click();
  await page.getByText("Action log").click();
  await expect(page.getByRole("row")).toHaveCount(4);
  await page.getByLabel("Filter by Order ID").fill("1046");
  await page.getByLabel("Action Type").selectOption("Updated");
  await expect(page.getByRole("row")).toHaveCount(2);
  const actions = await download(page, "order-actions.csv");
  expect(actions).toContain('"Updated order","ORD-1046","PACKED"');
  expect(actions).not.toContain("Tracked order");
  await page.getByRole("button", { name: "Orders", exact: true }).click();
  await page.locator("#list-order-id").fill("1046");
  await page.getByText("Fetch Orders").click();
  await expect(page.getByRole("row")).toHaveCount(2);
  const csv = await download(page, "orders.csv");
  expect(csv).toContain('"ORD-1046","CUS-08","PACKED"');
  expect(csv).not.toContain("ORD-1042");
  expect(JSON.parse(await download(page, "orders.json"))).toMatchObject([{ id: "ORD-1046", status: "PACKED" }]);
  await page.reload();
  await expect(page.getByRole("table")).toContainText("CREATED");
  expect(apiRequests).toEqual([]);
});

test("UC-UI-07 wraps very long identifiers and notes on mobile", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 800 });
  await page.goto("/");
  await page.getByText("Register Order").click();
  await page.locator("#register-order-id").fill("x".repeat(128));
  await page.locator("#register-customer-id").fill("y".repeat(128));
  await page.getByRole("button", { name: "Register", exact: true }).click();
  await page.getByText("Update Status").click();
  await page.getByLabel("Note").fill("z".repeat(1000));
  await page.getByRole("button", { name: "Update", exact: true }).click();
  await expect(page.getByText("z".repeat(1000))).toBeVisible();
  const overflow = await page.locator("body, tr, td, .card, .history p, .detail, .notice").evaluateAll(
    elements => elements.filter(el => el.scrollWidth > el.clientWidth + 1).map(el => el.tagName + "." + el.className)
  );
  expect(overflow).toEqual([]);
});
