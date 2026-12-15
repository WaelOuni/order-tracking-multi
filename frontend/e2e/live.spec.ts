import { randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";

test("UC-UI-01/02/03/06 vérifie une commande sur la pile réelle", async ({ page, baseURL }) => {
  const id = "e2e-" + randomUUID();
  await page.goto("/");
  expect(new URL(page.url()).origin).toBe(new URL(baseURL!).origin);
  await expect(page.getByLabel("Password")).toBeVisible();
  // Évite que le journal de locator.fill affiche le secret en cas de timeout.
  await page.evaluate(([username, password]) => {
    document.querySelector<HTMLInputElement>("input[name=username]")!.value = username;
    document.querySelector<HTMLInputElement>("input[name=password]")!.value = password;
  }, [process.env.APP_SECURITY_USER!, process.env.APP_SECURITY_PASSWORD!]);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();

  await page.getByText("Register Order").click();
  await page.locator("#register-order-id").fill(id);
  await page.locator("#register-customer-id").fill("customer-e2e");
  await page.getByRole("button", { name: "Register", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Created order · " + id);

  await page.getByText("Update Status").click();
  await page.locator("#update-status").selectOption("PACKED");
  await page.getByLabel("Note").fill("Ready for shipping");
  await page.getByRole("button", { name: "Update", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Updated order · " + id + " · PACKED");

  await page.getByLabel("Track by Order ID").fill(id);
  await page.getByRole("button", { name: "Track", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Tracked order · " + id + " · PACKED");
  await expect(page.getByText("Ready for shipping")).toBeVisible();

  await page.locator("#list-order-id").fill(id);
  await page.getByText("Fetch Orders").click();
  await expect(page.getByRole("table").getByRole("row")).toHaveCount(2);
  await expect(page.getByRole("table")).toContainText(id);
  await expect(page.getByRole("table")).toContainText("PACKED");
});
