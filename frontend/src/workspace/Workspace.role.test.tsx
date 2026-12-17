import { render, screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { Workspace } from "./Workspace";

async function show(role: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER") {
  const { api } = testApi(() => new Promise(() => {}));
  vi.spyOn(api, "effectiveModules").mockResolvedValue([
    { id: "mywork", label: "My Work", group: "Workspace", level: "READ_ONLY" },
  ]);
  render(
    <Workspace
      api={api}
      entities={entities}
      profile={{ ...profile, role }}
      onSignOut={vi.fn()}
      onAccessDenied={vi.fn()}
      onEntitiesChanged={vi.fn()}
    />,
  );
  return within(await screen.findByRole("complementary", { name: "Workspace navigation" }));
}

it("FR-UC15 the sidebar header names the signed-in user's own role, not a fixed one", async () => {
  const sidebar = await show("STANDARD_USER");
  const brand = sidebar.getByText("Air Concepts").parentElement!;
  expect(within(brand).getByText("Standard user")).toBeInTheDocument();
  expect(within(brand).queryByText(/financial admin/i)).not.toBeInTheDocument();
});

it("FR-UC15 the sidebar header shows Financial Admin only for a Financial Admin", async () => {
  const brand = (await show("FINANCIAL_ADMIN")).getByText("Air Concepts").parentElement!;
  expect(within(brand).getByText("Financial Admin")).toBeInTheDocument();
});

it("DEF-087 hides restricted destinations even when a direct URL is requested", async () => {
  window.history.replaceState({}, "", "/invoices");
  const { api } = testApi(() => new Promise(() => {}));
  vi.spyOn(api, "effectiveModules").mockResolvedValue([
    { id: "scheduling", label: "Scheduling", group: "Service", level: "READ_ONLY" },
    { id: "invoices", label: "Invoices", group: "Finance", level: "NO_ACCESS" },
  ]);
  render(
    <Workspace
      api={api}
      entities={entities}
      profile={profile}
      onSignOut={vi.fn()}
      onAccessDenied={vi.fn()}
      onEntitiesChanged={vi.fn()}
    />,
  );
  const sidebar = within(await screen.findByRole("navigation", { name: "Main navigation" }));
  expect(sidebar.queryByRole("button", { name: "Invoices" })).not.toBeInTheDocument();
  expect(sidebar.getByRole("button", { name: "Scheduling" })).toHaveAttribute(
    "aria-current",
    "page",
  );
  window.history.replaceState({}, "", "/");
});

it("DEF-087 independently shows only the two example read-only pages", async () => {
  const { api } = testApi(() => new Promise(() => {}));
  vi.spyOn(api, "effectiveModules").mockResolvedValue([
    { id: "forecast", label: "Forecast", group: "Finance", level: "READ_ONLY" },
    { id: "scheduling", label: "Scheduling", group: "Service", level: "READ_ONLY" },
    ...["requests", "invoices", "quotes", "vwork_jobs"].map((id) => ({
      id,
      label: id,
      group: "Test",
      level: "NO_ACCESS" as const,
    })),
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
  const nav = within(await screen.findByRole("navigation", { name: "Main navigation" }));
  expect(nav.getByRole("button", { name: "Forecast" })).toBeInTheDocument();
  expect(nav.getByRole("button", { name: "Scheduling" })).toBeInTheDocument();
  for (const label of ["Requests", "Invoices", "Quotes", "vWork jobs"])
    expect(nav.queryByRole("button", { name: label })).not.toBeInTheDocument();
});
