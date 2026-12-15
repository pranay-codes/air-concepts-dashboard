import { fireEvent, render, screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { Workspace } from "./Workspace";

it("DEF-020 mobile More exposes only authorised destinations", () => {
  vi.stubGlobal("matchMedia", () => ({
    matches: true,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  const { api } = testApi(() => new Promise(() => {}));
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
  const nav = within(screen.getByRole("navigation", { name: "Mobile navigation" }));
  expect(nav.getByRole("button", { name: "My Work" })).toBeInTheDocument();
  fireEvent.click(nav.getByRole("button", { name: "More" }));
  expect(nav.getByRole("button", { name: "Scheduling" })).toBeInTheDocument();
  expect(nav.queryByRole("button", { name: "Settings" })).not.toBeInTheDocument();
  vi.unstubAllGlobals();
});
