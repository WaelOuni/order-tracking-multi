import { defineConfig } from "@playwright/test";

// L'API et l'UI sont celles du conteneur déjà lancé. Ne pas enregistrer les
// requêtes authentifiées, captures, vidéos ou traces du formulaire de connexion.
const baseURL = process.env.BASE_URL;
if (!baseURL || !process.env.APP_SECURITY_USER || !process.env.APP_SECURITY_PASSWORD) {
  throw new Error("Set BASE_URL, APP_SECURITY_USER and APP_SECURITY_PASSWORD to test a running instance.");
}

export default defineConfig({
  testDir: "./e2e",
  testMatch: "live.spec.ts",
  timeout: 60_000,
  reporter: "dot",
  use: {
    baseURL,
    launchOptions: { executablePath: process.env.CHROMIUM_PATH },
    trace: "off",
    screenshot: "off",
    video: "off"
  }
});
