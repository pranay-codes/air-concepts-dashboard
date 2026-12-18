import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { ENTITY_B, entities, invoice, profile } from "../test/fixtures";
import { Workspace } from "./Workspace";

const job = (entityId: string, entityName: string) => ({
  id: "8001",
  entityId,
  entityName,
  reference: "JOB-8001",
  customerName: "Example customer",
  vworkStatus: "COMPLETED",
  deleted: false,
  invoicingStatus: "READY_TO_INVOICE",
  nextAction: "READY_TO_INVOICE",
  historic: false,
  syncedAt: "2026-12-02T01:00:00Z",
  version: 1,
});
const empty = {
  needsAction: [],
  waiting: [],
  needsAttention: [],
  generatedAt: "2026-12-02T00:00:00Z",
  truncated: false,
};
const shell = (api: ReturnType<typeof testApi>["api"]) => (
  <Workspace
    api={api}
    entities={entities}
    profile={{ ...profile, role: "DIRECTOR" }}
    onSignOut={vi.fn()}
    onAccessDenied={vi.fn()}
    onEntitiesChanged={vi.fn()}
  />
);

describe("GL-VJ-07 and GL-VJ-08 navigation between pages", () => {
  // The workspace remembers the last entity, so each test starts from the first one.
  beforeEach(() => localStorage.clear());

  it("lists vWork jobs in the navigation", async () => {
    const { api } = testApi(() => new Promise(() => {}));
    render(shell(api));
    const nav = within(await screen.findByRole("navigation", { name: "Main navigation" }));
    expect(nav.getByRole("button", { name: "vWork jobs" })).toBeInTheDocument();
  });

  it("opens the job in its own entity from a My Work invoicing action", async () => {
    await import("../workitems/MyWork");
    await import("../vworkjobs/VworkJobs");
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/my-work"))
        return { ...empty, vworkJobs: [job(ENTITY_B, entities[1]!.displayName)] };
      if (url.pathname.includes("/vwork-jobs/8001"))
        return { job: job(ENTITY_B, entities[1]!.displayName), notes: [], events: [] };
      return new Promise(() => {});
    });
    render(shell(api));
    fireEvent.change(await screen.findByLabelText("Entity"), { target: { value: "__all__" } });
    fireEvent.click(await screen.findByRole("button", { name: /Ready to Invoice JOB-8001/ }));
    expect(await screen.findByRole("heading", { name: "JOB-8001" })).toBeInTheDocument();
    expect(
      fetcher.mock.calls.some(([url]) =>
        String(url).includes(`/entities/${ENTITY_B}/vwork-jobs/8001`),
      ),
    ).toBe(true);
    expect(screen.getByLabelText("Entity")).toHaveValue(ENTITY_B);
  });

  it("GL-VJ-07 shows the linked job on an invoice and opens it", async () => {
    const linked = {
      ...invoice(),
      linkedJob: { vworkJobId: "8001", reference: "JOB-8001", quoteNumber: "Q-100" },
    };
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/invoices"))
        return { items: [linked], page: 1, pageSize: 25, itemCount: 1, pageCount: 1 };
      if (url.pathname.includes("/vwork-jobs/8001"))
        return { job: job(entities[0]!.id, entities[0]!.displayName), notes: [], events: [] };
      return new Promise(() => {});
    });
    render(shell(api));
    fireEvent.click(await screen.findByRole("button", { name: "Invoices" }));
    const link = (await screen.findAllByRole("button", { name: "JOB-8001" }))[0]!;
    expect(screen.getAllByText(/Quote Q-100/).length).toBeGreaterThan(0);
    fireEvent.click(link);
    expect(await screen.findByRole("heading", { name: "JOB-8001" })).toBeInTheDocument();
  });
});

it("DEF-019 restores a copied record address and follows browser history", async () => {
  const { api } = testApi((url) => {
    if (url.pathname.includes("/vwork-jobs/8001"))
      return { job: job(ENTITY_B, entities[1]!.displayName), notes: [], events: [] };
    return new Promise(() => {});
  });
  window.history.replaceState(null, "", `/vworkjobs/${ENTITY_B}/8001`);
  render(shell(api));
  expect(await screen.findByRole("heading", { name: "JOB-8001" })).toBeInTheDocument();
  expect(screen.getByLabelText("Entity")).toHaveValue(ENTITY_B);
  fireEvent.click(screen.getByRole("button", { name: "Invoices" }));
  expect(window.location.pathname).toBe(`/invoices/${ENTITY_B}`);
  window.history.back();
  await waitFor(() => expect(window.location.pathname).toBe(`/vworkjobs/${ENTITY_B}/8001`));
  expect(await screen.findByRole("heading", { name: "JOB-8001" })).toBeInTheDocument();
  window.history.forward();
  await waitFor(() =>
    expect(screen.getByRole("button", { name: "Invoices" })).toHaveAttribute(
      "aria-current",
      "page",
    ),
  );
});

it("DEF-019 does not fetch a linked record for an unavailable organisation", async () => {
  const { api, fetcher } = testApi(() => new Promise(() => {}));
  window.history.replaceState(null, "", "/vworkjobs/unavailable/8001");
  render(shell(api));
  expect(
    await screen.findByText("This organisation is unavailable to your account."),
  ).toBeInTheDocument();
  expect(fetcher.mock.calls.some(([url]) => String(url).includes("/vwork-jobs/8001"))).toBe(false);
});

it("SR-ACTION-02 opens the existing creation form for the selected entity", async () => {
  window.history.replaceState(null, "", "/invoices");
  localStorage.clear();
  const { api } = testApi(() => new Promise(() => {}));
  render(shell(api));
  fireEvent.change(await screen.findByLabelText("Entity"), { target: { value: ENTITY_B } });
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  const dialog = await screen.findByRole("dialog", { name: "New service request" });
  expect(within(dialog).getByLabelText("Entity")).toHaveValue(ENTITY_B);
});

it("SR-ACTION-02 hides the global action for read-only request access", async () => {
  window.history.replaceState(null, "", "/invoices");
  const { api } = testApi(() => new Promise(() => {}));
  vi.mocked(api.effectiveModules).mockResolvedValue([
    { id: "invoices", label: "Invoices", group: "Test", level: "READ_ONLY" },
    { id: "requests", label: "Requests", group: "Test", level: "READ_ONLY" },
  ]);
  render(shell(api));
  await screen.findByRole("navigation", { name: "Main navigation" });
  expect(screen.queryByRole("button", { name: "New Request" })).not.toBeInTheDocument();
});
