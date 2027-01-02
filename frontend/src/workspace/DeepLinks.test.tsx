import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { ENTITY_B, INVOICE_A, entities, invoice, profile } from "../test/fixtures";
import { detail, summary } from "../servicerequests/testData";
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
    expect(nav.getByRole("link", { name: "vWork jobs" })).toBeInTheDocument();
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
    fireEvent.click(await screen.findByRole("link", { name: /Create invoice JOB-8001/ }));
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
    fireEvent.click(await screen.findByRole("link", { name: "Invoices" }));
    const link = (await screen.findAllByRole("link", { name: "JOB-8001" }))[0]!;
    expect(screen.getAllByText(/Quote Q-100/).length).toBeGreaterThan(0);
    fireEvent.click(link);
    expect(await screen.findByRole("heading", { name: "JOB-8001" })).toBeInTheDocument();
  });
});

describe("INV-NAV invoice details navigation", () => {
  beforeEach(() => localStorage.clear());
  const QUOTE_ITEM = "00000000-0000-4000-8000-0000000000b1";
  const REQUEST = "00000000-0000-4000-8000-0000000000c1";
  const detailFor = (xeroUrl?: string) => ({
    invoice: {
      ...invoice({ number: "INV-0081", status: "DRAFT", overdue: false }),
      linkedJob: {
        vworkJobId: "8001",
        reference: "JOB-8001",
        quoteNumber: "QU-0064",
        quoteItemId: QUOTE_ITEM,
        serviceRequestId: REQUEST,
        serviceRequestReference: "SR-0007",
      },
    },
    subtotal: "100.00",
    tax: "15.00",
    amountPaid: "0.00",
    amountCredited: "0.00",
    lines: [],
    payments: [],
    ...(xeroUrl ? { xeroUrl } : {}),
  });

  it("INV-NAV-02 shows links to the service request, quote, job and Xero, and opens the quote", async () => {
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith(`/invoices/${INVOICE_A}`))
        return detailFor("https://go.xero.com/app/!abc12/invoicing/edit/" + INVOICE_A);
      return new Promise(() => {});
    });
    window.history.replaceState(null, "", `/invoices/${entities[0]!.id}/${INVOICE_A}`);
    render(shell(api));
    expect(await screen.findByRole("heading", { name: "Invoice INV-0081" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Open service request SR-0007/ })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open job JOB-8001" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Edit in Xero/ })).toHaveAttribute("target", "_blank");
    fireEvent.click(screen.getByRole("link", { name: "Open quote QU-0064" }));
    await waitFor(() =>
      expect(window.location.pathname).toBe(`/jobs/${entities[0]!.id}/${QUOTE_ITEM}`),
    );
    expect(fetcher.mock.calls.every(([url]) => !String(url).includes(`/${ENTITY_B}/`))).toBe(true);
  });

  it("INV-NAV-03 offers no Xero link when the server gives none, and stays read-only", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith(`/invoices/${INVOICE_A}`)) return detailFor();
      return new Promise(() => {});
    });
    window.history.replaceState(null, "", `/invoices/${entities[0]!.id}/${INVOICE_A}`);
    render(shell(api));
    expect(await screen.findByRole("heading", { name: "Invoice INV-0081" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Xero/ })).not.toBeInTheDocument();
    expect(screen.getByText(/Read-only Xero record/)).toBeInTheDocument();
  });

  it("INV-NAV-04 explains an invoice that is no longer available and still offers Back", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith(`/invoices/${INVOICE_A}`))
        return new Response(JSON.stringify({ code: "NOT_FOUND" }), {
          status: 404,
          headers: { "Content-Type": "application/json" },
        });
      return new Promise(() => {});
    });
    window.history.replaceState(null, "", `/invoices/${entities[0]!.id}/${INVOICE_A}`);
    render(shell(api));
    expect(await screen.findByRole("button", { name: "Back to invoices" })).toBeInTheDocument();
    expect(await screen.findByRole("alert")).toBeInTheDocument();
  });

  it("INV-NAV-02 Back returns to the page the invoice was opened from", async () => {
    const entity = entities[0]!.id;
    const { api } = testApi((url) => {
      if (url.pathname.endsWith(`/invoices/${INVOICE_A}`)) return detailFor();
      if (url.pathname.includes("/vwork-jobs/8001"))
        return {
          job: {
            ...job(entity, entities[0]!.displayName),
            invoice: { xeroInvoiceId: INVOICE_A, number: "INV-0081", status: "DRAFT" },
          },
          notes: [],
          events: [],
        };
      return new Promise(() => {});
    });
    window.history.replaceState({ workspaceIndex: 0 }, "", `/vworkjobs/${entity}/8001`);
    render(shell(api));
    fireEvent.click(await screen.findByRole("link", { name: "INV-0081" }));
    expect(await screen.findByRole("heading", { name: "Invoice INV-0081" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Back to vWork jobs" }));
    await waitFor(() => expect(window.location.pathname).toBe(`/vworkjobs/${entity}/8001`));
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
  fireEvent.click(screen.getByRole("link", { name: "Invoices" }));
  expect(window.location.pathname).toBe(`/invoices/${ENTITY_B}`);
  window.history.back();
  await waitFor(() => expect(window.location.pathname).toBe(`/vworkjobs/${ENTITY_B}/8001`));
  expect(await screen.findByRole("heading", { name: "JOB-8001" })).toBeInTheDocument();
  window.history.forward();
  await waitFor(() =>
    expect(screen.getByRole("link", { name: "Invoices" })).toHaveAttribute("aria-current", "page"),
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

it("DEF-087 shows the global request action for a Standard User with request write access", async () => {
  const { api } = testApi(() => new Promise(() => {}));
  vi.mocked(api.effectiveModules).mockResolvedValue([
    { id: "requests", label: "Requests", group: "Test", level: "READ_WRITE" },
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
  expect(await screen.findByRole("button", { name: "New Request" })).toBeInTheDocument();
});

it("HEADER-01 keeps one global request action on the Requests page", async () => {
  window.history.replaceState(null, "", "/requests");
  const { api } = testApi(() => new Promise(() => {}));
  render(shell(api));
  expect(await screen.findByRole("heading", { name: "Requests" })).toBeInTheDocument();
  const buttons = screen.getAllByRole("button", { name: "New Request" });
  expect(buttons).toHaveLength(1);
  expect(buttons[0]!.closest("header.context-bar")).not.toBeNull();
  // HEADER-02: New Request follows the Entity selector, ahead of the connection and sync controls.
  const group = buttons[0]!.closest(".context-primary")!;
  expect(group.querySelector(".entity-selector")).not.toBeNull();
  expect(
    group.querySelector(".entity-selector")!.compareDocumentPosition(buttons[0]!) &
      Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy();
  expect(group.parentElement!.querySelector(".connection-info")).not.toBeNull();
  fireEvent.click(buttons[0]!);
  expect(await screen.findByRole("dialog", { name: "New service request" })).toBeInTheDocument();
});

describe("SR-NA-04 returning to the service request", () => {
  beforeEach(() => localStorage.clear());

  it("opens the quote from the next action and offers the way back", async () => {
    const id = "00000000-0000-4000-8000-0000000000c2";
    const entityId = entities[0]!.id;
    const request = {
      ...detail,
      summary: { ...summary, id, entityId, status: "QUOTE_OUT", nextAction: "FOLLOW_UP_QUOTE" },
      quotes: [{ id: "q1", quoteNumber: "QU-0064", xeroStatus: "SENT", stage: "QUOTED" }],
    };
    const { api } = testApi((url) => {
      if (url.pathname.endsWith(`/service-requests/${id}`)) return request;
      if (url.pathname.endsWith(`/service-requests/${id}/timeline`))
        return { items: [], truncated: false };
      return new Promise(() => {});
    });
    window.history.replaceState(null, "", `/requests/${entityId}/${id}`);
    render(shell(api));
    fireEvent.click(
      await screen.findByRole("button", { name: "Follow up the quote" }, { timeout: 10000 }),
    );
    await waitFor(() => expect(window.location.pathname).toBe(`/jobs/${entityId}/q1`));
    fireEvent.click(screen.getByRole("button", { name: /Back to service request/ }));
    await waitFor(() => expect(window.location.pathname).toBe(`/requests/${entityId}/${id}`));
    expect(
      screen.queryByRole("button", { name: /Back to service request/ }),
    ).not.toBeInTheDocument();
  }, 20000);
});
