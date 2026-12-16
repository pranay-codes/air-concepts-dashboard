import "@testing-library/jest-dom/vitest";

import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";

// Vitest globals are off, so Testing Library does not unmount rendered trees between tests by itself.
afterEach(() => {
  cleanup();
  window.history.replaceState(null, "", "/");
  // Remembered preferences (for example the scheduling calendar view) must not leak between tests.
  window.localStorage.clear();
});
