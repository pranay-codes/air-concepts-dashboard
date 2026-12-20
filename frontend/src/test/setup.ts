import "@testing-library/jest-dom/vitest";

import { cleanup, render } from "@testing-library/react";
import { createElement } from "react";
import { afterEach, beforeEach } from "vitest";
import { Toaster } from "../ui/toast/Toaster";
import { toast } from "../ui/toast/toastStore";

// Notifications are shown by one Toaster; mounting it here lets a test render any page and read its toasts.
beforeEach(() => {
  render(createElement(Toaster));
});

// Vitest globals are off, so Testing Library does not unmount rendered trees between tests by itself.
afterEach(() => {
  cleanup();
  toast.clear();
  window.history.replaceState(null, "", "/");
  // Remembered preferences (for example the scheduling calendar view) must not leak between tests.
  window.localStorage.clear();
});
