import { fireEvent, render, screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { Workspace } from "./Workspace";

it("DEF-020 mobile More exposes only authorised destinations", async () => {
  vi.stubGlobal("matchMedia", () => ({
    matches: true,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  const { api } = testApi(() => new Promise(() => {}));
  vi.spyOn(api, "effectiveModules").mockResolvedValue([
    { id: "mywork", label: "My Work", group: "Workspace", level: "READ_ONLY" },
    { id: "scheduling", label: "Scheduling", group: "Service", level: "READ_ONLY" },
    { id: "settings", label: "Settings", group: "Administration", level: "NO_ACCESS" },
  ]);
  render(
    <Workspace
      api={api}
      entities={entities}
      profile={{ ...profile, role: "STANDARD_USER" }}
      onSignOut={vi.fn()}
      onAccessDenied={vi.fn()}
      onEntitiesChanged={vi.fn()}
    />,
  );
  const nav = within(await screen.findByRole("navigation", { name: "Mobile navigation" }));
  expect(nav.getByRole("button", { name: "My Work" })).toBeInTheDocument();
  fireEvent.click(nav.getByRole("button", { name: "More" }));
  expect(nav.getByRole("button", { name: "Scheduling" })).toBeInTheDocument();
  expect(nav.queryByRole("button", { name: "Settings" })).not.toBeInTheDocument();
  vi.unstubAllGlobals();
});
