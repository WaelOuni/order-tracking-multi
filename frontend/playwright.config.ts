import { defineConfig, devices } from "@playwright/test";

const baseURL = "http://127.0.0.1:5173";
const demoURL = "http://127.0.0.1:5174";

export default defineConfig({
  testDir: "./e2e",
  use: {
    ...devices["Desktop Chrome"],
    launchOptions: { executablePath: process.env.CHROMIUM_PATH },
    trace: "on-first-retry"
  },
  // Deux serveurs indépendants empêchent une variable .env locale de changer les tests.
  webServer: [baseURL, demoURL].map(url => ({
    command: "npm run dev -- --host 127.0.0.1 --bypass-lock --strictPort --port " + new URL(url).port,
    url,
    env: { VITE_DEMO: String(url === demoURL), VITE_API_BASE_URL: "" }
  })),
  projects: [
    { name: "chromium", testMatch: "order-console.spec.ts", use: { baseURL } },
    { name: "demo", testMatch: "demo.spec.ts", use: { baseURL: demoURL } }
  ]
});
