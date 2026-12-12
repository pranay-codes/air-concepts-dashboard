import { render, screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, profile } from "../test/fixtures";
import { Workspace } from "./Workspace";

function show(role: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER") {
  const { api } = testApi(() => new Promise(() => {}));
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
  return within(screen.getByRole("complementary", { name: "Workspace navigation" }));
}

it("FR-UC15 the sidebar header names the signed-in user's own role, not a fixed one", () => {
  const sidebar = show("STANDARD_USER");
  const brand = sidebar.getByText("Air Concepts").parentElement!;
  expect(within(brand).getByText("Standard user")).toBeInTheDocument();
  expect(within(brand).queryByText(/financial admin/i)).not.toBeInTheDocument();
});

it("FR-UC15 the sidebar header shows Financial Admin only for a Financial Admin", () => {
  const brand = show("FINANCIAL_ADMIN").getByText("Air Concepts").parentElement!;
  expect(within(brand).getByText("Financial Admin")).toBeInTheDocument();
});
