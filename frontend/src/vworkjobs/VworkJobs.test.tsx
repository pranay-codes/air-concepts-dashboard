import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { testApi } from "../test/api";
import { entities, invoice, profile } from "../test/fixtures";
import { renderWithSync } from "../test/sync";
import { isVworkNote } from "./contracts";
import { VworkJobs } from "./VworkJobs";

const entity = entities[0]!;
const uuid = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;
const job = (id: string, overrides: object = {}) => ({
  id,
  entityId: entity.id,
  entityName: entity.displayName,
  reference: `JOB-${id}`,
  customerName: "Example customer",
  description: "Heat pump service",
  vworkStatus: "COMPLETED",
  completedAt: "2026-12-01T01:00:00Z",
  deleted: false,
  invoicingStatus: "READY_TO_INVOICE",
  nextAction: "READY_TO_INVOICE",
  historic: false,
  syncedAt: "2026-12-02T01:00:00Z",
  version: 1,
  ...overrides,
});
const page = (items: object[], extra: object = {}) => ({
  items,
  page: 1,
  pageSize: 25,
  pageCount: 1,
  itemCount: items.length,
  generatedAt: "2026-12-02T01:00:00Z",
  ...extra,
});
const detail = (j: object) => ({ job: j, notes: [], events: [] });
const view = (api: ReturnType<typeof testApi>["api"], role = profile.role, extra = {}) => (
  <VworkJobs
    api={api}
    entity={entity}
    profile={{ ...profile, role }}
    onAccessDenied={vi.fn()}
    {...extra}
  />
);
const ok = (url: URL) =>
  url.pathname.endsWith("/staff") ? [{ id: uuid(30), displayName: "Finance Person" }] : null;

it("DEF-087 read-only job access hides invoice modifications", async () => {
  const { api } = testApi((url) =>
    url.pathname.endsWith("/vwork-jobs/1") ? detail(job("1")) : (ok(url) ?? page([job("1")])),
  );
  render(view(api, "FINANCIAL_ADMIN", { target: "1", readOnly: true }));
  expect(await screen.findByRole("heading", { name: /JOB-1/ })).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /link existing invoice/i })).not.toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /create draft invoice/i })).not.toBeInTheDocument();
});

it("DEF-087 job access without invoices hides invoice filters and protected status", async () => {
  const restricted = job("1", { invoicingStatus: "RESTRICTED", nextAction: undefined });
  const { api } = testApi((url) => ok(url) ?? page([restricted]));
  render(view(api, "STANDARD_USER", { invoiceAccess: "NO_ACCESS" }));
  expect(await screen.findByText("Not available")).toBeInTheDocument();
  expect(screen.queryByLabelText("Invoicing status")).not.toBeInTheDocument();
  expect(screen.getAllByRole("tab")).toHaveLength(1);
});

it("DEF-087 quote linking follows quote access independently of invoice access", async () => {
  const restricted = job("1", { invoicingStatus: "RESTRICTED", nextAction: undefined });
  const { api } = testApi((url) =>
    url.pathname.endsWith("/vwork-jobs/1") ? detail(restricted) : (ok(url) ?? page([restricted])),
  );
  render(
    view(api, "FINANCIAL_ADMIN", { target: "1", invoiceAccess: "NO_ACCESS", canReadQuotes: true }),
  );
  expect(await screen.findByRole("button", { name: /link.*quote/i })).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /create draft invoice/i })).not.toBeInTheDocument();
});

describe("GL-VJ-05 manual invoice selection", () => {
  it("explains when no eligible invoice matches", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/invoices"))
        return { items: [], page: 1, pageSize: 100, pageCount: 1, itemCount: 0 };
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing invoice" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing invoice" });
    fireEvent.change(within(dialog).getByRole("combobox"), { target: { value: "INV-9999" } });
    expect(
      await within(dialog).findByText("No unlinked invoices match this search."),
    ).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: "Link invoice" })).toBeDisabled();
  });
  it("waits 300 ms after typing before searching", async () => {
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/invoices"))
        return { items: [], page: 1, pageSize: 100, pageCount: 1, itemCount: 0 };
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing invoice" }));
    const input = screen.getByRole("combobox", { name: "Invoice number" });
    vi.useFakeTimers();
    try {
      fireEvent.change(input, { target: { value: "INV-0072" } });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(299);
      });
      expect(fetcher.mock.calls.some(([url]) => String(url).includes("/invoices?"))).toBe(false);
      await act(async () => {
        await vi.advanceTimersByTimeAsync(1);
      });
      expect(fetcher.mock.calls.some(([url]) => String(url).includes("search=INV-0072"))).toBe(
        true,
      );
    } finally {
      vi.useRealTimers();
    }
  });
  it("shows search errors and does not allow linking", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/invoices"))
        return new Response(JSON.stringify({ code: "XERO_UNAVAILABLE" }), { status: 503 });
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing invoice" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing invoice" });
    fireEvent.change(within(dialog).getByRole("combobox"), { target: { value: "INV-0072" } });
    expect(await within(dialog).findByRole("alert")).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: "Retry search" })).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: "Link invoice" })).toBeDisabled();
  });
  it("prioritises an exact match, selects by mouse and clears the selection on editing", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/invoices"))
        return {
          items: [
            invoice({ id: uuid(47), number: "INV-00720" }),
            invoice({ id: uuid(48), number: "INV-0072" }),
          ],
          page: 1,
          pageSize: 100,
          pageCount: 1,
          itemCount: 2,
        };
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing invoice" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing invoice" });
    const input = within(dialog).getByRole("combobox");
    fireEvent.change(input, { target: { value: "INV-0072" } });
    const choices = await within(dialog).findAllByRole("option");
    expect(choices[0]).toHaveTextContent("INV-0072");
    expect(choices[0]).not.toHaveTextContent("INV-00720");
    fireEvent.click(choices[0]!);
    expect(input).toHaveAttribute("aria-expanded", "false");
    expect(within(dialog).getByRole("button", { name: "Link invoice" })).toBeEnabled();
    fireEvent.change(input, { target: { value: "INV-0073" } });
    expect(within(dialog).getByRole("button", { name: "Link invoice" })).toBeDisabled();
  });
  it("finds an unlinked exact match beyond the first provider page", async () => {
    const linked = invoice({
      id: uuid(45),
      linkedJob: { vworkJobId: "2", invoicingStatus: "INVOICED" },
    });
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/invoices")) {
        const current = Number(url.searchParams.get("page"));
        return {
          items:
            current === 1
              ? Array.from({ length: 100 }, (_, index) => ({ ...linked, id: uuid(index + 100) }))
              : [invoice({ id: uuid(46), number: "INV-0074" })],
          page: current,
          pageSize: 100,
          pageCount: 2,
          itemCount: 101,
        };
      }
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing invoice" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing invoice" });
    fireEvent.change(within(dialog).getByRole("combobox"), { target: { value: "INV-0074" } });
    expect(await within(dialog).findByRole("option", { name: /INV-0074/ })).toBeInTheDocument();
  });
  it("searches by invoice number, excludes linked invoices and submits the selected invoice ID", async () => {
    const selected = invoice({ id: uuid(44), number: "INV-0072", contact: "Example customer" });
    const linked = invoice({
      id: uuid(45),
      number: "INV-0073",
      linkedJob: { vworkJobId: "2", invoicingStatus: "INVOICED" },
    });
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/invoices"))
        return { items: [selected, linked], page: 1, pageSize: 100, pageCount: 1, itemCount: 2 };
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      if (url.pathname.endsWith("/invoice-link")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing invoice" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing invoice" });
    const input = within(dialog).getByRole("combobox", { name: "Invoice number" });
    expect(within(dialog).getByRole("button", { name: "Link invoice" })).toBeDisabled();
    fireEvent.change(input, {
      target: { value: "INV-0072" },
    });
    await waitFor(() =>
      expect(fetcher.mock.calls.some(([url]) => String(url).includes("search=INV-0072"))).toBe(
        true,
      ),
    );
    expect(
      await within(dialog).findByRole("option", { name: /INV-0072.*Example customer/ }),
    ).toBeInTheDocument();
    expect(within(dialog).queryByText("INV-0073")).not.toBeInTheDocument();
    fireEvent.keyDown(input, { key: "ArrowDown" });
    fireEvent.keyDown(input, { key: "Enter" });
    expect(input).toHaveAttribute("aria-expanded", "false");
    fireEvent.click(within(dialog).getByRole("button", { name: "Link invoice" }));
    await waitFor(() =>
      expect(
        fetcher.mock.calls.some(
          ([, init]) => init?.method === "POST" && String(init.body).includes(uuid(44)),
        ),
      ).toBe(true),
    );
  });
});

describe("GL-VJ-13 manual quote selection", () => {
  it("selects and links a matching quote", async () => {
    const item = {
      id: uuid(70),
      entityId: entity.id,
      entityName: entity.displayName,
      xeroQuoteId: uuid(71),
      quoteNumber: "QU-007",
      customerName: "Example customer",
      xeroQuoteStatus: "ACCEPTED",
      stage: "TO_SCHEDULE",
      stageEnteredAt: "2026-12-01T01:00:00Z",
      daysInStage: 0,
      late: false,
      version: 1,
      flags: [],
      attention: [],
    };
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/work-items"))
        return { items: [item], page: 1, pageSize: 100, total: 1, totalPages: 1 };
      if (url.pathname.endsWith("/quote-link")) return detail(job("1", { version: 2 }));
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing quote" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing quote" });
    fireEvent.change(within(dialog).getByRole("combobox"), { target: { value: "QU-007" } });
    fireEvent.click(await within(dialog).findByRole("option"));
    fireEvent.click(within(dialog).getByRole("button", { name: "Link quote" }));
    await waitFor(() =>
      expect(
        fetcher.mock.calls.some(
          ([url, init]) =>
            String(url).endsWith("/quote-link") &&
            JSON.parse(String(init?.body)).workItemId === item.id,
        ),
      ).toBe(true),
    );
  });
  it("offers a search for a job without a quote and requires a selection", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/work-items"))
        return { items: [], page: 1, pageSize: 100, total: 0, totalPages: 0 };
      if (url.pathname.endsWith("/vwork-jobs/1")) return detail(job("1"));
      return ok(url) ?? page([job("1")]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: "Link existing quote" }));
    const dialog = screen.getByRole("dialog", { name: "Link an existing quote" });
    fireEvent.change(within(dialog).getByRole("combobox"), { target: { value: "QU-999" } });
    expect(
      await within(dialog).findByText("No unlinked quotes match this search."),
    ).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: "Link quote" })).toBeDisabled();
  });
});

describe("GL-VJ-03 vWork jobs page", () => {
  it("shows the four tabs and sends the chosen tab to the server", async () => {
    const { api, fetcher } = testApi((url) => ok(url) ?? page([job("1")]));
    render(view(api));
    await screen.findByText("1 job found");
    for (const name of [
      "All Jobs",
      "Completed, Not Invoiced",
      "Invoice Created — Not Sent",
      "Invoiced",
    ])
      expect(screen.getByRole("tab", { name })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("tab", { name: "Invoiced" }));
    await waitFor(() => expect(String(fetcher.mock.calls.at(-1)![0])).toContain("tab=INVOICED"));
  });

  it("shows vWork status apart from invoicing status with the required columns", async () => {
    const { api } = testApi(() => page([job("1", { invoicingStatus: "INVOICE_CREATED" })]));
    render(view(api));
    await screen.findByText("1 job found");
    const table = within(screen.getByRole("table"));
    for (const header of [
      "Reference",
      "Customer",
      "Description",
      "Entity",
      "vWork status",
      "Quote",
      "Invoice",
      "Invoicing status",
      "Assigned to",
      "Next action",
      "Note sync",
    ])
      expect(table.getByRole("columnheader", { name: new RegExp(header) })).toBeInTheDocument();
    expect(table.getAllByText("Completed").length).toBeGreaterThanOrEqual(2);
    expect(table.getByText("Invoice Created")).toBeInTheDocument();
  });

  it("explains an empty view", async () => {
    const { api } = testApi(() => page([]));
    render(view(api));
    expect(await screen.findByText(/No vWork jobs have been synced/)).toBeInTheDocument();
  });

  it("offers a retry when loading fails", async () => {
    const { api } = testApi(
      () => new Response(JSON.stringify({ code: "XERO_UNAVAILABLE" }), { status: 503 }),
    );
    render(view(api));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Retry jobs" })).toBeInTheDocument();
  });

  it("refuses a page containing another entity's job", async () => {
    const { api } = testApi(() => page([job("1", { entityId: uuid(99) })]));
    render(view(api));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.queryByText("JOB-1")).not.toBeInTheDocument();
  });

  it("shows no selection controls to a standard user", async () => {
    const { api } = testApi(() => page([job("1")]));
    render(view(api, "STANDARD_USER"));
    await screen.findByText("1 job found");
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Mark as Invoiced" })).not.toBeInTheDocument();
  });
});

describe("vWork job sheet attachment", () => {
  it.each([
    [undefined, "Create job sheet"],
    [{ status: "ATTACHED", retryScheduled: false }, "Recreate job sheet"],
  ])("offers %s for a linked invoice", async (sheet, label) => {
    const draft = job("1", {
      invoicingStatus: "INVOICE_CREATED",
      nextAction: "REVIEW_AND_SEND",
      invoice: { xeroInvoiceId: uuid(44), number: "INV-44", status: "DRAFT" },
    });
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/job-sheet"))
        return { ...detail(draft), jobSheet: { status: "PENDING", retryScheduled: true } };
      if (url.pathname.endsWith("/vwork-jobs/1")) return { ...detail(draft), jobSheet: sheet };
      return ok(url) ?? page([draft]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    fireEvent.click(await screen.findByRole("button", { name: label }));
    if (label === "Recreate job sheet") {
      const dialog = screen.getByRole("dialog", { name: "Recreate job sheet?" });
      fireEvent.click(within(dialog).getByRole("button", { name: "Replace job sheet" }));
    }
    expect(await screen.findByText("Job sheet is being prepared.")).toBeInTheDocument();
    expect(fetcher.mock.calls.filter(([, init]) => init?.method === "POST")).toHaveLength(1);
  });

  it("keeps the confirmed invoice visible and retries only the attachment", async () => {
    const draft = job("1", {
      invoicingStatus: "INVOICE_CREATED",
      nextAction: "REVIEW_AND_SEND",
      invoice: { xeroInvoiceId: uuid(44), number: "INV-44", status: "DRAFT" },
    });
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/job-sheet/retry"))
        return { ...detail(draft), jobSheet: { status: "PENDING", retryScheduled: true } };
      if (url.pathname.endsWith("/vwork-jobs/1"))
        return {
          ...detail(draft),
          jobSheet: { status: "FAILED", error: "XERO_SCOPE_REQUIRED", retryScheduled: false },
        };
      return ok(url) ?? page([draft]);
    });
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    expect(await screen.findByText("INV-44")).toBeInTheDocument();
    expect(await screen.findByText("Job sheet attachment failed.")).toBeInTheDocument();
    expect(screen.getByText(/reconnect this Xero organisation/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Retry job sheet attachment" }));
    expect(await screen.findByText("Job sheet is being prepared.")).toBeInTheDocument();
    expect(
      fetcher.mock.calls.filter(([, init]) => init?.method === "POST").map(([url]) => String(url)),
    ).toEqual([expect.stringMatching(/\/vwork-jobs\/1\/job-sheet\/retry$/)]);
  });
});

describe("GL-VJ-06 bulk Mark as Invoiced", () => {
  const jobs = [job("1"), job("2"), job("3")];

  it("selects one job, all on the page and shows the count", async () => {
    const { api } = testApi((url) => ok(url) ?? page(jobs));
    render(view(api));
    await screen.findByText("3 jobs found");
    expect(screen.getByRole("button", { name: "Mark as Invoiced" })).toBeDisabled();
    fireEvent.click(screen.getByRole("checkbox", { name: "Select JOB-1" }));
    expect(screen.getByText("1 job selected")).toBeInTheDocument();
    const all = screen.getByRole("checkbox", { name: "Select all jobs on this page" });
    expect(all).toHaveAttribute("aria-checked", "mixed");
    fireEvent.click(all);
    expect(screen.getByText("3 jobs selected")).toBeInTheDocument();
    expect(all).toHaveAttribute("aria-checked", "true");
    fireEvent.click(all);
    expect(screen.getByText("0 jobs selected")).toBeInTheDocument();
  });

  it("asks for confirmation, sends the selected ids once and lists each result", async () => {
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/mark-invoiced"))
        return {
          selected: 3,
          updated: 1,
          alreadyInvoiced: 1,
          needsReview: 0,
          failed: 1,
          results: [
            { jobId: "1", outcome: "UPDATED", reference: "INV-001234" },
            { jobId: "2", outcome: "ALREADY_INVOICED" },
            { jobId: "3", outcome: "FAILED", reason: "INVOICE_NOT_SENT" },
          ],
        };
      return ok(url) ?? page(jobs);
    });
    render(view(api));
    await screen.findByText("3 jobs found");
    fireEvent.click(screen.getByRole("checkbox", { name: "Select all jobs on this page" }));
    fireEvent.click(screen.getByRole("button", { name: "Mark as Invoiced" }));
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByText("Mark 3 selected jobs as Invoiced?")).toBeInTheDocument();
    expect(fetcher.mock.calls.some(([url]) => String(url).endsWith("/mark-invoiced"))).toBe(false);
    fireEvent.click(within(dialog).getByRole("button", { name: "Mark 3 jobs as Invoiced" }));
    const summary = await within(dialog).findByLabelText("Results summary");
    expect(within(summary).getByText("Selected").nextSibling).toHaveTextContent("3");
    expect(within(summary).getByText("Failed").nextSibling).toHaveTextContent("1");
    expect(within(dialog).getByText("The invoice has not been sent.")).toBeInTheDocument();
    const calls = fetcher.mock.calls.filter(([url]) => String(url).endsWith("/mark-invoiced"));
    expect(calls).toHaveLength(1);
    expect(JSON.parse(String(calls[0]![1]?.body))).toEqual({ jobIds: ["1", "2", "3"] });
  });

  it("AC-12: reports a job without a sent Xero invoice as updated and marked manually", async () => {
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/mark-invoiced"))
        return {
          selected: 1,
          updated: 1,
          alreadyInvoiced: 0,
          needsReview: 0,
          failed: 0,
          results: [{ jobId: "1", outcome: "UPDATED", reason: "MARKED_MANUALLY" }],
        };
      return ok(url) ?? page(jobs);
    });
    render(view(api));
    await screen.findByText("3 jobs found");
    fireEvent.click(screen.getByRole("checkbox", { name: "Select JOB-1" }));
    fireEvent.click(screen.getByRole("button", { name: "Mark as Invoiced" }));
    const dialog = await screen.findByRole("dialog");
    expect(
      within(dialog).getByText(/without a sent Xero invoice is marked manually/),
    ).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole("button", { name: "Mark as Invoiced" }));
    const summary = await within(dialog).findByLabelText("Results summary");
    expect(within(summary).getByText("Updated").nextSibling).toHaveTextContent("1");
    expect(within(summary).getByText("Needs review").nextSibling).toHaveTextContent("0");
    expect(
      within(dialog).getByText("Marked as Invoiced without a sent Xero invoice."),
    ).toBeInTheDocument();
  });

  it("AC-12: accepts the generic vWork note a manual mark queues, and still rejects unknown kinds", () => {
    const note = {
      id: uuid(90),
      kind: "MARKED_INVOICED",
      status: "PENDING",
      attempts: 0,
      body: "invoiced",
    };
    expect(isVworkNote(note)).toBe(true);
    expect(isVworkNote({ ...note, kind: "SOMETHING_ELSE" })).toBe(false);
  });

  it("keeps a failed request visible and does not claim success", async () => {
    const { api } = testApi((url) =>
      url.pathname.endsWith("/mark-invoiced")
        ? new Response(JSON.stringify({ code: "XERO_UNAVAILABLE" }), { status: 503 })
        : (ok(url) ?? page(jobs)),
    );
    render(view(api));
    await screen.findByText("3 jobs found");
    fireEvent.click(screen.getByRole("checkbox", { name: "Select JOB-2" }));
    fireEvent.click(screen.getByRole("button", { name: "Mark as Invoiced" }));
    const dialog = await screen.findByRole("dialog");
    fireEvent.click(within(dialog).getByRole("button", { name: "Mark as Invoiced" }));
    expect(await within(dialog).findByRole("alert")).toBeInTheDocument();
    expect(within(dialog).queryByLabelText("Results summary")).not.toBeInTheDocument();
  });

  it("clears the selection when the tab changes", async () => {
    const { api } = testApi((url) => ok(url) ?? page(jobs));
    render(view(api));
    await screen.findByText("3 jobs found");
    fireEvent.click(screen.getByRole("checkbox", { name: "Select JOB-1" }));
    fireEvent.click(screen.getByRole("tab", { name: "Invoiced" }));
    await waitFor(() => expect(screen.getByText("0 jobs selected")).toBeInTheDocument());
  });
});

describe("GL-VJ-05 vWork job record", () => {
  it("opens a job from a link target and shows its quote, invoice and separate statuses", async () => {
    const full = job("7", {
      invoicingStatus: "INVOICE_CREATED",
      nextAction: "REVIEW_AND_SEND",
      quote: {
        workItemId: uuid(5),
        xeroQuoteId: uuid(6),
        quoteNumber: "Q-100",
        xeroQuoteStatus: "ACCEPTED",
        workflowStage: "JOB_CREATED",
      },
      invoice: { xeroInvoiceId: uuid(7), number: "INV-001234", status: "DRAFT", total: "115.00" },
    });
    const shown = vi.fn();
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-jobs/7") ? detail(full) : (ok(url) ?? page([full])),
    );
    render(view(api, profile.role, { target: "7", onTargetShown: shown }));
    expect(await screen.findByRole("heading", { name: "JOB-7" })).toBeInTheDocument();
    expect(shown).toHaveBeenCalled();
    expect(screen.getByText("Review and Send Invoice")).toBeInTheDocument();
    expect(screen.getByText("Xero quote status: ACCEPTED")).toBeInTheDocument();
    expect(screen.getByText("INV-001234")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Create draft invoice" })).not.toBeInTheDocument();
  });

  it("offers Create draft invoice for a ready job and never auto-creates one", async () => {
    const ready = job("8");
    const { api, fetcher } = testApi((url) =>
      url.pathname.endsWith("/vwork-jobs/8") ? detail(ready) : (ok(url) ?? page([ready])),
    );
    render(view(api, profile.role, { target: "8" }));
    expect(await screen.findByRole("button", { name: "Create draft invoice" })).toBeInTheDocument();
    expect(fetcher.mock.calls.some(([, init]) => init?.method === "POST")).toBe(false);
  });

  it("asks for billing details when the job has no quote and invents none", async () => {
    const ready = job("9");
    const { api } = testApi((url) => {
      if (url.pathname.endsWith("/invoice-review"))
        return { jobId: "9", source: "BILLING", billingRequired: true, lineCount: 0 };
      return url.pathname.endsWith("/vwork-jobs/9") ? detail(ready) : (ok(url) ?? page([ready]));
    });
    render(view(api, profile.role, { target: "9" }));
    fireEvent.click(await screen.findByRole("button", { name: "Create draft invoice" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText("Billing details")).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: "Review invoice" })).toBeDisabled();
    expect(
      within(dialog).queryByRole("button", { name: "Create draft invoice" }),
    ).not.toBeInTheDocument();
    expect((within(dialog).getByLabelText("Unit amount") as HTMLInputElement).value).toBe("");
  });

  it("confirms the linked draft and shows job sheet progress until Xero confirms the attachment", async () => {
    const ready = job("10");
    const draft = job("10", {
      invoicingStatus: "INVOICE_CREATED",
      nextAction: "REVIEW_AND_SEND",
      invoice: { xeroInvoiceId: uuid(45), number: "INV-45", status: "DRAFT" },
    });
    const note = {
      id: uuid(46),
      kind: "DRAFT_CREATED",
      status: "POSTED",
      attempts: 1,
      body: "invoice - INV-45",
    };
    const interval = vi.spyOn(window, "setInterval");
    let created = false;
    let attached = false;
    const { api, fetcher } = testApi((url) => {
      if (url.pathname.endsWith("/invoice-review"))
        return {
          jobId: "10",
          source: "QUOTE",
          billingRequired: false,
          customer: "Example customer",
          reference: "J-10 / Q-100",
          quoteNumber: "Q-100",
          lineCount: 2,
          total: "100.00",
          currency: "NZD",
          fingerprint: "a".repeat(64),
        };
      if (url.pathname.endsWith("/invoice")) {
        created = true;
        return { operationId: uuid(77), outcome: "CREATED" };
      }
      return url.pathname.endsWith("/vwork-jobs/10")
        ? created
          ? {
              ...detail(draft),
              notes: [note],
              jobSheet: {
                status: attached ? "ATTACHED" : "PENDING",
                retryScheduled: !attached,
                error: null,
              },
            }
          : detail(ready)
        : (ok(url) ?? page([ready]));
    });
    render(view(api, profile.role, { target: "10" }));
    fireEvent.click(await screen.findByRole("button", { name: "Create draft invoice" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText("J-10 / Q-100")).toBeInTheDocument();
    expect(fetcher.mock.calls.some(([url]) => String(url).endsWith("/invoice"))).toBe(false);
    fireEvent.click(within(dialog).getByRole("button", { name: "Create draft invoice" }));
    expect(await screen.findByText("Draft invoice created in Xero.")).toBeInTheDocument();
    expect(await screen.findByText("INV-45")).toBeInTheDocument();
    const progress = screen.getByText("Job sheet is being prepared.");
    expect(progress.closest("dd")).toHaveTextContent("INV-45");
    expect(screen.getByText(/invoice - INV-45/)).toBeInTheDocument();
    attached = true;
    const poll = interval.mock.calls.find(([, delay]) => delay === 10_000)?.[0];
    interval.mockRestore();
    expect(typeof poll).toBe("function");
    if (typeof poll === "function") act(() => poll());
    const confirmation = await screen.findByText("Job sheet attached.");
    expect(confirmation.closest("dd")).toHaveTextContent("INV-45");
    const write = fetcher.mock.calls.find(([url]) => String(url).endsWith("/invoice"))!;
    expect(JSON.parse(String(write[1]?.body))).toEqual({ version: 1, fingerprint: "a".repeat(64) });
  });

  it("shows nothing to act on for a standard user", async () => {
    const ready = job("11");
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-jobs/11") ? detail(ready) : page([ready]),
    );
    render(view(api, "STANDARD_USER", { target: "11" }));
    await screen.findByRole("heading", { name: "JOB-11" });
    expect(screen.queryByRole("button", { name: "Create draft invoice" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Refresh from vWork" })).not.toBeInTheDocument();
  });

  it("reports a failed note separately from the invoice without a manual retry action", async () => {
    const invoiced = job("12", { invoicingStatus: "INVOICED", nextAction: undefined });
    const note = {
      id: uuid(40),
      kind: "INVOICED",
      status: "FAILED",
      attempts: 2,
      body: "invoice - INV-001234",
      error: "VWORK_JOB_NOT_FOUND",
    };
    const { api, fetcher } = testApi((url) => {
      return url.pathname.endsWith("/vwork-jobs/12")
        ? { ...detail({ ...invoiced, note }), notes: [note] }
        : (ok(url) ?? page([invoiced]));
    });
    render(view(api, profile.role, { target: "12" }));
    expect(await screen.findByText(/Latest: Failed — retry/)).toBeInTheDocument();
    expect(screen.getByText(/VWORK_JOB_NOT_FOUND/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Retry vWork note" })).not.toBeInTheDocument();
    expect(fetcher.mock.calls.some(([url]) => String(url).includes("/notes/"))).toBe(false);
  });
});

describe("GL-SYNC-10 vWork jobs reload after a workflow sync", () => {
  function serve() {
    let synced = false;
    const { api, fetcher } = testApi(
      (url) =>
        ok(url) ??
        page([
          job("1", {
            invoicingStatus: synced ? "INVOICED" : "INVOICE_CREATED",
            nextAction: synced ? undefined : "REVIEW_AND_SEND",
          }),
        ]),
    );
    const shown = renderWithSync(view(api));
    const lists = () =>
      fetcher.mock.calls.map(([url]) => String(url)).filter((url) => !url.includes("/staff"));
    return {
      fetcher,
      lists,
      finishSync: (revisions: Record<string, number>) => {
        synced = true;
        shown.finishSync(revisions);
      },
    };
  }

  it("shows the new status on the chosen tab without a page action", async () => {
    const { fetcher, lists, finishSync } = serve();
    await screen.findByText("1 job found");
    fireEvent.click(screen.getByRole("tab", { name: "Invoice Created — Not Sent" }));
    await waitFor(() => expect(lists()).toHaveLength(2));
    await screen.findByText("1 job found");
    expect(screen.queryByRole("button", { name: /refresh|sync/i })).toBeNull();
    finishSync({ [entity.id]: 1 });
    await waitFor(() => expect(lists()).toHaveLength(3));
    expect(await within(screen.getByRole("table")).findByText("Invoiced")).toBeInTheDocument();
    expect(lists()[2]).toBe(lists()[1]);
    expect(screen.getByRole("tab", { name: "Invoice Created — Not Sent" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(fetcher.mock.calls.every(([, init]) => init?.method === "GET")).toBe(true);
  });

  it("ignores a sync of another entity", async () => {
    const { lists, finishSync } = serve();
    await screen.findByText("1 job found");
    finishSync({ [uuid(99)]: 1 });
    expect(lists()).toHaveLength(1);
    expect(within(screen.getByRole("table")).getByText("Invoice Created")).toBeInTheDocument();
  });
});

describe("GL-VJ-DL job detail layout", () => {
  it("GL-VJ-DL-01 shows the status, next action and both invoicing actions in the status header", async () => {
    const ready = job("20");
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-jobs/20") ? detail(ready) : (ok(url) ?? page([ready])),
    );
    render(view(api, profile.role, { target: "20" }));
    const header = await screen.findByRole("region", { name: "Next step" });
    expect(
      within(header).getByText("Ready to Invoice", { selector: ".badge" }),
    ).toBeInTheDocument();
    expect(within(header).getByText(/Next action/)).toHaveTextContent("Ready to Invoice");
    const create = within(header).getByRole("button", { name: "Create draft invoice" });
    const link = within(header).getByRole("button", { name: "Link existing invoice" });
    expect(create).toHaveClass("primary");
    expect(link).not.toHaveClass("primary");
    expect(create).toBeEnabled();
    expect(
      within(header).getByRole("combobox", { name: "Assigned user for JOB-20" }),
    ).toBeVisible();
    expect(within(header).getByText("Linked quote")).toBeInTheDocument();
    expect(within(header).getByText("Linked invoice")).toBeInTheDocument();
  });

  it("GL-VJ-DL-14 explains in visible text why invoicing actions are unavailable", async () => {
    const open = job("21", {
      vworkStatus: "ASSIGNED",
      completedAt: undefined,
      invoicingStatus: "NOT_COMPLETED",
      nextAction: undefined,
    });
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-jobs/21") ? detail(open) : (ok(url) ?? page([open])),
    );
    render(view(api, profile.role, { target: "21" }));
    const create = await screen.findByRole("button", { name: "Create draft invoice" });
    const link = screen.getByRole("button", { name: "Link existing invoice" });
    expect(create).toBeDisabled();
    expect(link).toBeDisabled();
    expect(create).toHaveAccessibleDescription("Available when the job is completed in vWork.");
    expect(link).toHaveAccessibleDescription("Available when the job is completed in vWork.");
    expect(screen.getByText("Available when the job is completed in vWork.")).toBeVisible();
  });

  it("GL-VJ-DL-15 keeps Create draft invoice busy after creation until the job reloads", async () => {
    const ready = job("22");
    const draft = job("22", {
      version: 2,
      invoicingStatus: "INVOICE_CREATED",
      nextAction: "REVIEW_AND_SEND",
      invoice: { xeroInvoiceId: uuid(52), number: "INV-52", status: "DRAFT" },
    });
    let created = false;
    let release: () => void = () => {};
    const reloaded = new Promise<void>((resolve) => (release = resolve));
    const { api } = testApi(async (url) => {
      if (url.pathname.endsWith("/invoice-review"))
        return {
          jobId: "22",
          source: "QUOTE",
          billingRequired: false,
          customer: "Example customer",
          reference: "J-22 / Q-122",
          quoteNumber: "Q-122",
          lineCount: 1,
          total: "100.00",
          currency: "NZD",
          fingerprint: "b".repeat(64),
        };
      if (url.pathname.endsWith("/invoice")) {
        created = true;
        return { operationId: uuid(78), outcome: "CREATED" };
      }
      if (url.pathname.endsWith("/vwork-jobs/22")) {
        if (!created) return detail(ready);
        await reloaded;
        return detail(draft);
      }
      return ok(url) ?? page([ready]);
    });
    render(view(api, profile.role, { target: "22" }));
    fireEvent.click(await screen.findByRole("button", { name: "Create draft invoice" }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByText("J-22 / Q-122");
    fireEvent.click(within(dialog).getByRole("button", { name: "Create draft invoice" }));
    expect(await screen.findByText("Draft invoice created in Xero.")).toBeInTheDocument();
    const create = screen.getByRole("button", { name: "Create draft invoice" });
    expect(create).toBeDisabled();
    expect(create).toHaveAttribute("aria-busy", "true");
    release();
    expect(await screen.findByText("INV-52")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Create draft invoice" })).not.toBeInTheDocument();
  });
});

describe("DEF-007 open a job in vWork", () => {
  const show = async (overrides: object) => {
    const open = job("1", overrides);
    const { api } = testApi((url) =>
      url.pathname.endsWith("/vwork-jobs/1") ? detail(open) : (ok(url) ?? page([open])),
    );
    render(view(api, "FINANCIAL_ADMIN", { target: "1" }));
    await screen.findByRole("heading", { name: "vWork notes" });
  };

  it("links the job page to the job in vWork, in a new tab", async () => {
    await show({ vworkUrl: "https://go.vworkapp.com/html_client/jobs/53573969" });
    const link = screen.getByRole("link", { name: "Open in vWork" });
    expect(link).toHaveAttribute("href", "https://go.vworkapp.com/html_client/jobs/53573969");
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
  });

  it("shows no link when the server provides none", async () => {
    await show({});
    expect(screen.queryByRole("link", { name: "Open in vWork" })).not.toBeInTheDocument();
  });
});
