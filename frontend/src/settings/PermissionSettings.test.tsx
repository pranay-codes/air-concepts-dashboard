import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ApiError } from "../api/client";
import { testApi } from "../test/api";
import { PermissionSettings } from "./PermissionSettings";
import type { PermissionLevel, PermissionMatrix } from "./permissionContracts";

const modules = [
  { id: "overview", label: "Overview", group: "Workspace" },
  { id: "scheduling", label: "Scheduling", group: "Service" },
  { id: "quotes", label: "Quotes", group: "Service" },
  { id: "invoices", label: "Invoices", group: "Finance" },
];
const row = (level: PermissionLevel) => modules.map((m) => ({ ...m, level }));
const matrix: PermissionMatrix = {
  modules,
  users: [
    {
      id: "director",
      displayName: "Director",
      role: "DIRECTOR",
      active: true,
      modules: row("READ_WRITE"),
    },
    {
      id: "user",
      displayName: "Employee",
      role: "STANDARD_USER",
      active: true,
      modules: row("NO_ACCESS"),
    },
    {
      id: "gone",
      displayName: "Former",
      role: "STANDARD_USER",
      active: false,
      modules: row("READ_ONLY"),
    },
  ],
};
function setup() {
  const { api } = testApi(() => new Promise(() => {}));
  vi.spyOn(api, "permissions").mockResolvedValue(matrix);
  const save = vi.spyOn(api, "savePermissions").mockResolvedValue(matrix);
  const onDirty = vi.fn();
  render(<PermissionSettings api={api} onDirty={onDirty} />);
  return { save, onDirty };
}
async function choose(name: string, level: string) {
  fireEvent.click(await screen.findByRole("button", { name: new RegExp(`^${name}:`) }));
  fireEvent.click(screen.getByRole("menuitemradio", { name: new RegExp(level) }));
}
afterEach(() => vi.restoreAllMocks());

it("DEF-087 saves an individual grant while Director access remains locked", async () => {
  const { save, onDirty } = setup();
  await screen.findByRole("table");
  expect(
    screen.queryByRole("button", { name: /^Scheduling permission for Director/ }),
  ).not.toBeInTheDocument();
  expect(screen.getAllByText("Director access").length).toBe(modules.length);
  await choose("Scheduling permission for Employee", "Read Only");
  expect(screen.getByText("1 unsaved change")).toBeInTheDocument();
  expect(onDirty).toHaveBeenLastCalledWith(true);
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith([
      { userId: "user", moduleId: "scheduling", previous: "NO_ACCESS", level: "READ_ONLY" },
    ]),
  );
  expect(await screen.findByText("Permissions saved.")).toBeInTheDocument();
  expect(onDirty).toHaveBeenLastCalledWith(false);
});

it("DEF-087 lists modules in a flat list without category rows and shows each user's role", async () => {
  setup();
  const table = await screen.findByRole("table");
  expect(
    within(table)
      .getAllByRole("rowheader")
      .map((c) => c.textContent),
  ).toEqual(["Overview", "Scheduling", "Quotes", "Invoices"]);
  expect(within(table).getByText("Standard User")).toBeInTheDocument();
  expect(within(table).getByText(/Inactive/)).toBeInTheDocument();
  expect(
    within(table).queryByRole("button", { name: /permission for Former/ }),
  ).not.toBeInTheDocument();
});

it("DEF-087 badge menu supports keyboard use and Escape", async () => {
  setup();
  const badge = await screen.findByRole("button", { name: /^Scheduling permission for Employee/ });
  fireEvent.click(badge);
  const items = screen.getAllByRole("menuitemradio");
  expect(items.map((i) => i.textContent)).toEqual([
    expect.stringContaining("Read & Write"),
    expect.stringContaining("Read Only"),
    expect.stringContaining("No Access"),
  ]);
  expect(items[2]).toHaveFocus();
  fireEvent.keyDown(items[2]!, { key: "ArrowUp" });
  expect(items[1]).toHaveFocus();
  fireEvent.keyDown(items[1]!, { key: "Escape" });
  expect(screen.queryByRole("menu")).not.toBeInTheDocument();
  expect(badge).toHaveFocus();
});

it("DEF-087 filters by search and role and clears them", async () => {
  setup();
  await screen.findByRole("table");
  fireEvent.change(screen.getByLabelText("Filter by role"), { target: { value: "DIRECTOR" } });
  expect(within(screen.getByRole("table")).queryByText("Employee")).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Clear filters" }));
  expect(screen.queryByLabelText("Filter by category")).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("Search users or modules"), {
    target: { value: "invoic" },
  });
  expect(screen.queryByRole("rowheader", { name: "Scheduling" })).not.toBeInTheDocument();
  expect(screen.getByRole("rowheader", { name: "Invoices" })).toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("Search users or modules"), { target: { value: "zzz" } });
  expect(screen.getByText(/No matching modules or users/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Clear filters" }));
  expect(screen.getByRole("rowheader", { name: "Scheduling" })).toBeInTheDocument();
});

it("DEF-087 keeps pending changes when switching view and filters", async () => {
  setup();
  await choose("Scheduling permission for Employee", "Read & Write");
  fireEvent.click(screen.getByRole("button", { name: "By user view" }));
  fireEvent.change(screen.getByLabelText("Filter by role"), { target: { value: "STANDARD_USER" } });
  expect(screen.getByText("1 unsaved change")).toBeInTheDocument();
  expect(
    screen.getByRole("button", {
      name: /^Scheduling permission for Employee: Read & Write \(modified\)/,
    }),
  ).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Matrix view" }));
  fireEvent.click(screen.getByRole("button", { name: "Discard" }));
  expect(screen.queryByText(/unsaved change/)).not.toBeInTheDocument();
});

it("DEF-087 bulk set-all needs confirmation and never includes Directors", async () => {
  const { save } = setup();
  await screen.findByRole("table");
  expect(screen.queryByLabelText(/Set all permissions for Director/)).not.toBeInTheDocument();
  expect(screen.queryByLabelText(/Set all permissions for Former/)).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("Set all permissions for Employee"), {
    target: { value: "READ_ONLY" },
  });
  const dialog = await screen.findByRole("dialog");
  expect(dialog).toHaveTextContent(/Set 4 permissions for Employee to Read Only/);
  expect(screen.queryByText("1 unsaved change")).not.toBeInTheDocument();
  fireEvent.click(within(dialog).getByRole("button", { name: "Apply to 4 permissions" }));
  expect(await screen.findByText("4 unsaved changes")).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  await waitFor(() => expect(save).toHaveBeenCalled());
  const sent = save.mock.calls[0]![0];
  expect(sent.map((c) => [c.userId, c.moduleId, c.previous, c.level])).toEqual([
    ["user", "overview", "NO_ACCESS", "READ_ONLY"],
    ["user", "scheduling", "NO_ACCESS", "READ_ONLY"],
    ["user", "quotes", "NO_ACCESS", "READ_ONLY"],
    ["user", "invoices", "NO_ACCESS", "READ_ONLY"],
  ]);
});

it("DEF-087 a conflict keeps pending changes and shows an alert", async () => {
  const { save } = setup();
  save.mockRejectedValue(new ApiError(409, "CONFLICT" as never));
  await choose("Invoices permission for Employee", "Read Only");
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  expect(await screen.findByRole("alert")).toHaveTextContent(/changed elsewhere/);
  expect(screen.getByText("1 unsaved change")).toBeInTheDocument();
});

it("DEF-087 defaults to the by-user view on a phone", async () => {
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: true,
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
  setup();
  expect(await screen.findByLabelText("User")).toBeInTheDocument();
  expect(screen.queryByRole("table")).not.toBeInTheDocument();
  vi.unstubAllGlobals();
});

it("ADMIN-ROLE never lists an Admin on the Permissions page or in its role filter", async () => {
  const { api } = testApi(() => new Promise(() => {}));
  const withAdmin: PermissionMatrix = {
    ...matrix,
    users: [
      ...matrix.users,
      {
        id: "admin",
        displayName: "Administrator",
        role: "ADMIN",
        active: true,
        modules: row("READ_WRITE"),
      },
    ],
  };
  vi.spyOn(api, "permissions").mockResolvedValue(withAdmin);
  render(<PermissionSettings api={api} onDirty={vi.fn()} />);
  await screen.findByRole("table");
  expect(screen.queryByText("Administrator")).not.toBeInTheDocument();
  expect(screen.queryByRole("option", { name: /^Admin$/ })).not.toBeInTheDocument();
});
