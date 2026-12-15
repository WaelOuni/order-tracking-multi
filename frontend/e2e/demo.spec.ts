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

test("WF-01/02 prépare la file par ancienneté et actualise les compteurs", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 800 });
  await page.goto("/");
  await page.locator("#list-order-id").fill("1047");
  await page.getByRole("button", { name: "To pack 2" }).click();
  await expect(page.locator("#list-order-id")).toHaveValue("");
  await expect(page.locator("#list-status")).toHaveValue("CREATED");
  await expect(page.locator("tbody tr").first()).toContainText("ORD-1039");
  await page.getByLabel("Select ORD-1039").check();
  await page.getByLabel("Select ORD-1046").check();
  await page.getByRole("button", { name: "Pack selected (2)" }).click();
  await expect(page.getByRole("dialog")).toContainText("ORD-1046");
  await page.getByLabel("Note").fill("Station A");
  await page.getByRole("button", { name: "Confirm packing" }).click();
  await expect(page.getByRole("status")).toContainText("Packed 2 of 2 orders.");
  await expect(page.getByRole("button", { name: "To pack 0" })).toBeVisible();
  await page.getByRole("button", { name: "To ship 4" }).click();
  await page.getByRole("button", { name: "ORD-1046" }).click();
  await expect(page.locator("#snapshot")).toContainText("Station A");
  await page.getByText("Action log").click();
  await expect(page.getByRole("cell", { name: "Updated order" })).toHaveCount(2);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(360);
});

test("WF-04/05 expédie, livre et réceptionne un retour en conservant la référence", async ({ page }) => {
  await page.goto("/");
  const update = page.getByRole("button", { name: "Update", exact: true });
  const note = page.getByLabel("Note");
  await page.getByRole("button", { name: "ORD-1047" }).click();
  await page.getByText("Update Status").click();
  await page.getByLabel("Carrier", { exact: true }).fill("Poste");
  await note.fill("Handed over");
  await update.click();
  await expect(page.getByRole("alert")).toContainText("Enter both");
  await page.getByLabel("Tracking number", { exact: true }).fill("0012AB");
  await update.click();
  await expect(page.locator("#snapshot")).toContainText("0012AB");
  await page.getByText("Update Status").click();
  await note.fill("Signed for");
  await update.click();
  await page.getByText("Request return").click();
  await note.fill("Size too large");
  await update.click();
  await page.getByRole("button", { name: "Return requests 2" }).click();
  await page.getByRole("button", { name: "ORD-1047" }).click();
  await page.getByText("Resolve return").click();
  await page.locator("#update-status").selectOption("RETURNED");
  await note.fill("Parcel checked");
  await update.click();
  await expect(page.locator(".history li")).toHaveCount(6);
  await expect(page.locator(".history li").first()).toContainText("Parcel checked");
  await expect(page.locator("#snapshot")).toContainText("0012AB");
  await expect(page.getByRole("button", { name: "Return requests 1" })).toBeVisible();
  await expect(page.getByText("Resolve return")).toHaveCount(0);
  await page.getByText("Total orders").click();
  const csv = await download(page, "orders.csv");
  expect(csv).toContain('"Poste","0012AB"');
});
