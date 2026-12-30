import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { InvoiceNavigationContext } from "../invoices/navigation";
import type { LinkedJob, LinkedQuote, RequestAction, RequestDetail } from "./contracts";
import { RequestNextAction, type NextActionAccess } from "./RequestNextAction";
import { detail, summary } from "./testData";
import { actionLabels } from "./text";

const all: NextActionAccess = {
  openQuotes: true,
  openJobs: true,
  openSchedule: true,
  schedule: true,
};
const quote = (id: string, over: Partial<LinkedQuote> = {}): LinkedQuote => ({
  id,
  quoteNumber: id.toUpperCase(),
  xeroStatus: "SENT",
  stage: "QUOTED",
  expiryDate: null,
  expired: false,
  followUpDate: null,
  owner: null,
  total: null,
  currency: null,
  xeroUrl: null,
  ...over,
});
const job = (id: string, over: Partial<LinkedJob> = {}): LinkedJob => ({
  id,
  vworkJobId: `v-${id}`,
  reference: id.toUpperCase(),
  vworkStatus: "ASSIGNED",
  invoicingStatus: "NOT_COMPLETED",
  scheduled: false,
  workerName: null,
  invoiceNumber: null,
  invoiceStatus: null,
  invoiceUrl: null,
  ...over,
});
const visit = {
  id: "visit-1",
  kind: "QUOTING",
  status: "SCHEDULED",
  startsAt: "2026-12-19T19:00:00Z",
  endsAt: "2026-12-19T20:00:00Z",
  responsible: null,
  employeeNames: [],
  outcome: null,
  findings: null,
  chargeable: false,
  quoteItemId: null,
  jobId: null,
  syncStatus: null,
};

function show(
  nextAction: RequestAction,
  over: Partial<RequestDetail> = {},
  { readOnly = false, access = all, invoices = true } = {},
) {
  const handlers = {
    onBook: vi.fn(),
    onDraftQuote: vi.fn(),
    onCloseRequest: vi.fn(),
    onOpenQuote: vi.fn(),
    onOpenVworkJob: vi.fn(),
    onOpenSchedule: vi.fn(),
    onScheduleJob: vi.fn(),
  };
  const openInvoice = vi.fn();
  render(
    <InvoiceNavigationContext.Provider value={invoices ? { openInvoice } : null}>
      <RequestNextAction
        detail={{ ...detail, ...over, summary: { ...summary, nextAction } }}
        readOnly={readOnly}
        access={access}
        canEditQuotes
        handlers={handlers}
      />
    </InvoiceNavigationContext.Provider>,
  );
  return { ...handlers, openInvoice };
}
const press = (action: RequestAction) =>
  fireEvent.click(screen.getByRole("button", { name: actionLabels[action] }));

describe("SR-NA-01 next action destinations", () => {
  it.each(["ARRANGE_ASSESSMENT", "BOOK_VISIT"] as const)("%s opens booking", (action) => {
    const { onBook } = show(action);
    press(action);
    expect(onBook).toHaveBeenCalled();
  });

  it("COMPLETE_VISIT opens the booked assessment", () => {
    const { onOpenSchedule } = show("COMPLETE_VISIT", { appointments: [visit] });
    press("COMPLETE_VISIT");
    expect(onOpenSchedule).toHaveBeenCalledWith("visit-1");
  });

  it("PREPARE_QUOTE opens a draft quote in its editor", () => {
    const { onOpenQuote } = show("PREPARE_QUOTE", {
      quotes: [quote("q1", { xeroStatus: "DRAFT" })],
    });
    press("PREPARE_QUOTE");
    expect(onOpenQuote).toHaveBeenCalledWith("q1", true);
  });

  it("PREPARE_QUOTE with no quote starts a draft", () => {
    const { onDraftQuote } = show("PREPARE_QUOTE", {
      draftQuote: {
        canCreate: true,
        blockedReason: null,
        progress: "NONE",
        errorCode: null,
        confirmationRequired: false,
        defaultExpiryDate: "2027-01-01",
      },
    });
    press("PREPARE_QUOTE");
    expect(onDraftQuote).toHaveBeenCalled();
  });

  it.each(["FOLLOW_UP_QUOTE", "DECIDE_QUOTE"] as const)("%s opens the quote", (action) => {
    const over = action === "DECIDE_QUOTE" ? { xeroStatus: "DECLINED" } : {};
    const { onOpenQuote } = show(action, { quotes: [quote("q1", over)] });
    press(action);
    expect(onOpenQuote).toHaveBeenCalledWith("q1", false);
  });

  it("SCHEDULE_JOB schedules the unscheduled job", () => {
    const waiting = job("j2");
    const { onScheduleJob } = show("SCHEDULE_JOB", {
      jobs: [job("j1", { scheduled: true }), waiting],
    });
    press("SCHEDULE_JOB");
    expect(onScheduleJob).toHaveBeenCalledWith(waiting);
  });

  it.each([
    ["COMPLETE_JOB", job("j1", { scheduled: true })],
    ["CREATE_INVOICE", job("j1", { vworkStatus: "COMPLETED" })],
    ["REVIEW_INVOICE", job("j1", { invoicingStatus: "NEEDS_REVIEW" })],
  ] as const)("%s opens the job", (action, record) => {
    const { onOpenVworkJob } = show(action, { jobs: [record] });
    press(action);
    expect(onOpenVworkJob).toHaveBeenCalledWith("v-j1");
  });

  it.each([
    ["SEND_INVOICE", "INVOICE_CREATED"],
    ["AWAIT_PAYMENT", "INVOICED"],
  ] as const)("%s opens the invoice", (action, invoicingStatus) => {
    const { openInvoice } = show(action, {
      jobs: [job("j1", { invoicingStatus, invoiceId: "inv-1" })],
    });
    press(action);
    expect(openInvoice).toHaveBeenCalledWith("a", "inv-1");
  });

  it("falls back to the job when the invoice page is not permitted", () => {
    const { onOpenVworkJob } = show(
      "AWAIT_PAYMENT",
      { jobs: [job("j1", { invoicingStatus: "INVOICED", invoiceId: "inv-1" })] },
      { invoices: false },
    );
    press("AWAIT_PAYMENT");
    expect(onOpenVworkJob).toHaveBeenCalledWith("v-j1");
  });

  it("CONFIRM_CLOSE opens closing", () => {
    const { onCloseRequest } = show("CONFIRM_CLOSE");
    press("CONFIRM_CLOSE");
    expect(onCloseRequest).toHaveBeenCalled();
  });

  it("CLOSE_REQUEST opens closing", () => {
    const { onCloseRequest } = show("CLOSE_REQUEST");
    press("CLOSE_REQUEST");
    expect(onCloseRequest).toHaveBeenCalled();
  });

  it("shows no control when there is no further action", () => {
    show("NONE");
    expect(screen.getByText(actionLabels.NONE, { exact: false })).toBeVisible();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});

describe("SR-NA-02 several records", () => {
  it("lets the user choose which quote", () => {
    const { onOpenQuote } = show("FOLLOW_UP_QUOTE", { quotes: [quote("q1"), quote("q2")] });
    press("FOLLOW_UP_QUOTE");
    expect(onOpenQuote).not.toHaveBeenCalled();
    const list = screen.getByRole("list", { name: /Choose for/ });
    fireEvent.click(within(list).getByRole("button", { name: "Quote Q2" }));
    expect(onOpenQuote).toHaveBeenCalledWith("q2", false);
  });
});

describe("SR-NA-03 missing records and permissions", () => {
  const none: NextActionAccess = {
    openQuotes: false,
    openJobs: false,
    openSchedule: false,
    schedule: false,
  };

  it.each([
    "COMPLETE_VISIT",
    "PREPARE_QUOTE",
    "FOLLOW_UP_QUOTE",
    "DECIDE_QUOTE",
    "SCHEDULE_JOB",
    "COMPLETE_JOB",
    "CREATE_INVOICE",
    "REVIEW_INVOICE",
    "SEND_INVOICE",
    "AWAIT_PAYMENT",
  ] as const)("%s explains a missing record without a dead link", (action) => {
    show(action);
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.getByText(actionLabels[action], { exact: false })).toBeVisible();
  });

  it.each([
    ["ARRANGE_ASSESSMENT", {}],
    ["COMPLETE_VISIT", { appointments: [visit] }],
    ["FOLLOW_UP_QUOTE", { quotes: [quote("q1")] }],
    ["SCHEDULE_JOB", { jobs: [job("j1")] }],
    ["COMPLETE_JOB", { jobs: [job("j1", { scheduled: true })] }],
  ] as const)("%s is not offered without module access", (action, over) => {
    show(action, over as Partial<RequestDetail>, { access: none });
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.getByText(/do not have access/)).toBeVisible();
  });

  it.each([
    ["ARRANGE_ASSESSMENT", {}],
    ["SCHEDULE_JOB", { jobs: [job("j1")] }],
  ] as const)("%s is not offered to a read-only user", (action, over) => {
    show(action, over as Partial<RequestDetail>, { readOnly: true });
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("does not offer closing without the capability", () => {
    show("CONFIRM_CLOSE", { capabilities: { ...detail.capabilities, close: false } });
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});

describe("FR-01 and BUG-02 next actions", () => {
  const booking = {
    ...visit,
    id: "day-1",
    kind: "OPERATIONAL",
    jobType: "BREAKDOWN",
    bookingId: "day-1",
    bookingStatus: "FAILED",
  };
  it("opens the booking whose vWork job is missing", () => {
    const { onOpenSchedule } = show("CREATE_JOB", {
      appointments: [{ ...booking, id: "old", status: "CANCELLED" }, booking],
    });
    press("CREATE_JOB");
    expect(onOpenSchedule).toHaveBeenCalledExactlyOnceWith("day-1");
  });
  it("opens a chargeable visit's own draft invoice", () => {
    const { openInvoice } = show("SEND_INVOICE", {
      appointments: [
        {
          ...visit,
          status: "COMPLETED",
          invoice: { state: "CREATED", invoiceId: "inv-1", invoiceStatus: "DRAFT" },
        },
      ],
      jobs: [],
    });
    press("SEND_INVOICE");
    expect(openInvoice).toHaveBeenCalledWith(summary.entityId, "inv-1");
  });
  it("shows no invoice action when the server withholds the invoice", () => {
    show("SEND_INVOICE", { appointments: [{ ...visit, status: "COMPLETED" }], jobs: [] });
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});
