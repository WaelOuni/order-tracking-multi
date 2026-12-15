import "@testing-library/jest-dom/vitest";
import { vi } from "vitest";

// JSDOM ne simule pas encore l'ouverture modale. Le vrai dialogue est testé sous Chromium.
if (!HTMLDialogElement.prototype.showModal) {
  HTMLDialogElement.prototype.showModal = function () { this.open = true; };
  HTMLDialogElement.prototype.close = function () { this.open = false; };
}

// Le mode démo dispose de ses propres tests. Les tests de composants utilisent l'adaptateur HTTP simulé.
vi.stubEnv("VITE_DEMO", "false");
