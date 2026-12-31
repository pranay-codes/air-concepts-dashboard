import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import { ApiError } from "../api/client";
import type { RequestDetail } from "./contracts";
import { ServiceRequestDetail } from "./ServiceRequestDetail";
import { detail, director, entityA, fakeApi, summary } from "./testData";

function show(value: RequestDetail = detail, overrides: Record<string, unknown> = {}) {
  const fake = fakeApi({ get: vi.fn().mockResolvedValue(value), ...overrides });
  const handlers = {
    onBack: vi.fn(),
    onDeleted: vi.fn(),
    onOpenQuote: vi.fn(),
    onOpenVworkJob: vi.fn(),
    onOpenSchedule: vi.fn(),
    onBookVisit: vi.fn(),
    onOpenRequest: vi.fn(),
  };
  render(
    <ServiceRequestDetail
      api={fake.api}
      profile={director}
      entities={[entityA]}
      requestId="r1"
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      {...handlers}
    />,
  );
  return { ...fake, ...handlers };
}

const loaded = () => screen.findByRole("heading", { level: 1, name: /SR-0001/ });

afterEach(() => vi.restoreAllMocks());

test("SR-FR-08 SR-FR-20 shows the status, the next action and who has it", async () => {
  show();
  await loaded();
  expect(screen.getByText("New")).toBeInTheDocument();
  expect(screen.getByText("Book a visit or job")).toBeInTheDocument();
  expect(screen.getAllByText("Jay Example").length).toBeGreaterThan(0);
});

test("SR-COLS-01 groups appointments, quotes and jobs, in that order, apart from the activity", async () => {
  show();
  await loaded();
  const columns = screen.getByRole("region", { name: "Appointments" }).parentElement!;
  expect(
    within(columns)
      .getAllByRole("heading", { level: 2 })
      .map((heading) => heading.textContent),
  ).toEqual(["Appointments", "Quotes", "Jobs and invoices"]);
});

test("SR-FR-08 lets anyone change the assignee from a picker of staff", async () => {
  const { serviceRequests } = show();
  await loaded();
  expect(screen.queryByText("With")).not.toBeInTheDocument();
  const picker = await screen.findByRole("combobox", { name: "Assignee" });
  await waitFor(() => expect(picker).toBeEnabled());
  expect(picker).toHaveValue("jay");
  fireEvent.change(picker, { target: { value: "sam-staff" } });
  await waitFor(() => expect(serviceRequests.assign).toHaveBeenCalledWith("r1", 3, "sam-staff"));
  expect(await screen.findByText("Assignee changed.")).toBeInTheDocument();
});

test("SR-FR-08 shows a failed assignee change and keeps the page usable", async () => {
  const { serviceRequests } = show(detail, {
    assign: vi.fn().mockRejectedValue(new ApiError(409, "SERVICE_REQUEST_CHANGED")),
  });
  await loaded();
  const picker = await screen.findByRole("combobox", { name: "Assignee" });
  await waitFor(() => expect(picker).toBeEnabled());
  fireEvent.change(picker, { target: { value: "sam-staff" } });
  expect(await screen.findByRole("alert")).toBeInTheDocument();
  expect(serviceRequests.assign).toHaveBeenCalledTimes(1);
});

test("SR-FR-12 books an assessment with the request details filled in", async () => {
  const { onBookVisit } = show();
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Book a visit or job" }));
  expect(onBookVisit).toHaveBeenCalledWith({
    requestId: "r1",
    reference: "SR-0001",
    entityId: "a",
    customerName: "Kiwi Cafe",
    contactDetails: "Jo, 021 000 000",
    siteAddress: "1 Queen Street",
    description: "Heat pump not cooling",
    contact: null,
    preferredDate: detail.preferredDate,
  });
});

test.each([
  ["QUEUED", null, false],
  ["UNKNOWN", "XERO_OUTCOME_UNKNOWN", false],
  ["CREATED", null, false],
  ["FAILED", "INVOICE_LOOKUP_UNAVAILABLE", false],
  ["FAILED", "XERO_INVOICE_REJECTED", true],
] as const)("BUG-02 visit removal for %s %s", async (state, errorCode, removable) => {
  show({
    ...detail,
    capabilities: { ...detail.capabilities, unlink: true },
    appointments: [
      {
        id: "visit",
        kind: "QUOTING",
        status: "COMPLETED",
        startsAt: "2026-12-09T20:00:00Z",
        endsAt: "2026-12-09T21:00:00Z",
        responsible: null,
        employeeNames: [],
        outcome: "RESOLVED_ON_SITE",
        findings: "Replaced a fuse",
        chargeable: true,
        quoteItemId: null,
        jobId: null,
        syncStatus: null,
        invoice: { state, errorCode },
      },
    ],
  });
  await loaded();
  expect(!!screen.queryByRole("button", { name: /Remove appointment/ })).toBe(removable);
});

test("SR-FR-05 SR-FR-17 SR-FR-19 lists linked records with the visit findings, and opens each", async () => {
  const { onOpenQuote, onOpenVworkJob, onOpenSchedule } = show({
    ...detail,
    appointments: [
      {
        id: "v1",
        kind: "QUOTING",
        status: "COMPLETED",
        startsAt: "2026-12-09T20:00:00Z",
        endsAt: "2026-12-09T21:00:00Z",
        responsible: null,
        employeeNames: ["Jay Example"],
        outcome: "RESOLVED_ON_SITE",
        findings: "Replaced a fuse",
        chargeable: true,
        quoteItemId: null,
        jobId: null,
        syncStatus: null,
      },
    ],
    quotes: [
      {
        id: "q1",
        quoteNumber: "QU-0023",
        xeroStatus: "SENT",
        stage: "QUOTE_SENT",
        expiryDate: null,
        expired: false,
        followUpDate: null,
        owner: null,
        total: "1200.00",
        currency: "NZD",
        xeroUrl: null,
      },
    ],
    jobs: [
      {
        id: "j1",
        vworkJobId: "8001",
        reference: "104",
        vworkStatus: "completed",
        invoicingStatus: "INVOICE_CREATED",
        scheduled: true,
        workerName: "Jay Example",
        invoiceNumber: "INV-7",
        invoiceStatus: "DRAFT",
        invoiceUrl: null,
      },
    ],
  });
  await loaded();
  expect(screen.getByText("Replaced a fuse")).toBeInTheDocument();
  expect(screen.getByText(/Resolved on site/)).toBeInTheDocument();
  expect(screen.getByText(/INV-7/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("link", { name: "Open quote QU-0023" }));
  fireEvent.click(screen.getByRole("link", { name: "Open job 104" }));
  fireEvent.click(screen.getByRole("link", { name: /Open appointment/ }));
  expect(onOpenQuote).toHaveBeenCalledWith("a", "q1");
  expect(onOpenVworkJob).toHaveBeenCalledWith("a", "8001");
  expect(onOpenSchedule).toHaveBeenCalledWith("a", "v1");
});

test("SR-FR-06 links a record of the same entity with the current version", async () => {
  const { serviceRequests } = show();
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Link a record" }));
  const dialog = screen.getByRole("dialog");
  fireEvent.change(within(dialog).getByLabelText("Record type"), { target: { value: "QUOTE" } });
  const confirm = within(dialog).getByRole("button", { name: "Link record" });
  expect(confirm).toBeDisabled();
  fireEvent.click(await within(dialog).findByRole("radio", { name: /QU-0023/ }));
  expect(serviceRequests.link).not.toHaveBeenCalled();
  fireEvent.click(confirm);
  await waitFor(() => expect(serviceRequests.link).toHaveBeenCalledWith("r1", 3, "QUOTE", "q1"));
  expect(serviceRequests.choices).toHaveBeenLastCalledWith("a", "QUOTE", "", expect.anything());
});

test("SR-FR-08 linking a quote refreshes the request status and next action", async () => {
  const get = vi
    .fn()
    .mockResolvedValueOnce(detail)
    .mockResolvedValue({
      ...detail,
      summary: { ...detail.summary, status: "QUOTE_OUT", nextAction: "FOLLOW_UP_QUOTE" },
    });
  show(detail, { get });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Link a record" }));
  const dialog = screen.getByRole("dialog");
  fireEvent.change(within(dialog).getByLabelText("Record type"), { target: { value: "QUOTE" } });
  fireEvent.click(await within(dialog).findByRole("radio", { name: /QU-0023/ }));
  fireEvent.click(within(dialog).getByRole("button", { name: "Link record" }));
  expect(await screen.findByText("Quote with customer")).toBeInTheDocument();
  expect(screen.getByText("Follow up the quote")).toBeInTheDocument();
  expect(get).toHaveBeenCalledTimes(2);
});

test("SR-FR-08 shows each record's number, customer and status badge", async () => {
  show(detail, {
    choices: vi.fn().mockResolvedValue({
      items: [{ id: "j1", label: "104", customerName: "Kiwi Cafe", detail: "CANCELED" }],
      more: true,
    }),
  });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Link a record" }));
  const dialog = screen.getByRole("dialog");
  expect(within(dialog).getByRole("status")).toHaveTextContent("Searching…");
  fireEvent.change(within(dialog).getByLabelText("Record type"), { target: { value: "JOB" } });
  expect(await within(dialog).findByText("Cancelled")).toHaveClass("badge");
  expect(within(dialog).getByText("104")).toBeInTheDocument();
  expect(within(dialog).getByText("Kiwi Cafe")).toBeInTheDocument();
  expect(within(dialog).getByText(/Search to narrow the list/)).toBeInTheDocument();
});

test("SR-FR-08 searches as you type and never links a record that is no longer selected", async () => {
  const choices = vi.fn((_entity: string, _type: string, search: string) =>
    Promise.resolve({
      items: search ? [] : [{ id: "q1", label: "QU-0023", customerName: "", detail: "SENT" }],
      more: false,
    }),
  );
  const { serviceRequests } = show(detail, { choices });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Link a record" }));
  const dialog = screen.getByRole("dialog");
  const search = within(dialog).getByLabelText("Search by number or customer");
  expect(search).toHaveFocus();
  fireEvent.click(await within(dialog).findByRole("radio", { name: /QU-0023/ }));
  // Enter in the search field must not link the selected record.
  expect(fireEvent.keyDown(search, { key: "Enter" })).toBe(false);
  fireEvent.change(search, { target: { value: "zzz" } });
  expect(within(dialog).getByRole("button", { name: "Link record" })).toBeDisabled();
  expect(await within(dialog).findByText("No Xero quotes match “zzz”.")).toBeInTheDocument();
  expect(serviceRequests.link).not.toHaveBeenCalled();
});

test("SR-FR-08 says when nothing can be linked, and drops the selection on a type change", async () => {
  const choices = vi.fn((_entity: string, type: string) =>
    Promise.resolve({
      items:
        type === "QUOTE" ? [{ id: "q1", label: "QU-0023", customerName: "", detail: "SENT" }] : [],
      more: false,
    }),
  );
  show(detail, { choices });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Link a record" }));
  const dialog = screen.getByRole("dialog");
  fireEvent.click(await within(dialog).findByRole("radio", { name: /QU-0023/ }));
  fireEvent.change(within(dialog).getByLabelText("Record type"), {
    target: { value: "APPOINTMENT" },
  });
  expect(within(dialog).getByRole("button", { name: "Link record" })).toBeDisabled();
  expect(
    await within(dialog).findByText("No appointments are available to link."),
  ).toBeInTheDocument();
  expect(within(dialog).getByLabelText("Search by customer or address")).toBeInTheDocument();
});

test("SR-FR-09 closing needs a note, and unfinished work needs a second confirmation", async () => {
  const close = vi
    .fn()
    .mockRejectedValueOnce(new ApiError(409, "SERVICE_REQUEST_UNFINISHED_WORK"))
    .mockResolvedValue(detail);
  show(detail, { close });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Close request" }));
  const dialog = screen.getByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Close request" }));
  expect(within(dialog).getByText("Add a closing note.")).toBeInTheDocument();
  expect(close).not.toHaveBeenCalled();
  fireEvent.change(within(dialog).getByLabelText("Reason"), { target: { value: "LOST" } });
  fireEvent.change(within(dialog).getByLabelText("Closing note"), {
    target: { value: "Went elsewhere" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Close request" }));
  const confirm = await within(dialog).findByRole("checkbox", { name: /unfinished/ });
  fireEvent.click(confirm);
  fireEvent.click(within(dialog).getByRole("button", { name: "Close request" }));
  await waitFor(() =>
    expect(close).toHaveBeenLastCalledWith("r1", {
      version: 3,
      reason: "LOST",
      note: "Went elsewhere",
      confirmUnfinishedWork: true,
    }),
  );
});

test("SR-INT-07 offers only what the server allows", async () => {
  show({
    ...detail,
    capabilities: {
      edit: false,
      link: false,
      unlink: false,
      close: false,
      reopen: false,
      createContact: false,
      delete: false,
    },
  });
  await loaded();
  for (const name of ["Edit request", "Link a record", "Close request", "Create in Xero"])
    expect(screen.queryByRole("button", { name })).not.toBeInTheDocument();
});

test("SR-FR-28 opens the customer in Xero only when a link is available", async () => {
  show({
    ...detail,
    contact: {
      id: "c1",
      name: "Kiwi Cafe",
      xeroUrl: "https://go.xero.com/app/!abc/contacts/contact/c1",
    },
  });
  await loaded();
  const link = screen.getByRole("link", { name: /Open in Xero/ });
  expect(link).toHaveAttribute("href", "https://go.xero.com/app/!abc/contacts/contact/c1");
  expect(link).toHaveAttribute("rel", "noreferrer");
});

const creatable = {
  ...detail,
  capabilities: { ...detail.capabilities, createContact: true },
};

test("SR-FR-27 creates a Xero contact only after the user confirms", async () => {
  const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
  const createContact = vi
    .fn()
    .mockResolvedValue({ outcome: "CREATED", matches: [], contactId: "c1" });
  show(creatable, { createContact });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Create in Xero" }));
  expect(createContact).not.toHaveBeenCalled();
  confirm.mockReturnValue(true);
  fireEvent.click(screen.getByRole("button", { name: "Create in Xero" }));
  await waitFor(() => expect(createContact).toHaveBeenCalledWith("r1", 3, false));
  expect(await screen.findByText(/created in Xero/)).toBeInTheDocument();
});

test("SR-INT-05 an exact match is offered for linking and cannot be duplicated", async () => {
  vi.spyOn(window, "confirm").mockReturnValue(true);
  const createContact = vi.fn().mockResolvedValue({
    outcome: "MATCHES_FOUND",
    matches: [{ id: "c9", name: "kiwi cafe" }],
    contactId: null,
  });
  const { serviceRequests, raw } = show(creatable, { createContact });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Create in Xero" }));
  fireEvent.click(await screen.findByRole("button", { name: "Link kiwi cafe" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
  expect(raw.resolveScheduleContact).toHaveBeenCalledWith("a", "c9");
  expect(serviceRequests.save.mock.calls[0]?.[1]).toMatchObject({
    xeroContactId: "c9",
    version: 3,
  });
  expect(screen.queryByRole("button", { name: "Create new anyway" })).not.toBeInTheDocument();
});

test("a closed request shows why, and can be reopened", async () => {
  const { serviceRequests } = show({
    ...detail,
    summary: { ...summary, status: "CLOSED", nextAction: "NONE" },
    closeReason: "LOST",
    closingNote: "Went elsewhere",
    closedAt: "2026-12-10T00:00:00Z",
    capabilities: { ...detail.capabilities, close: false, reopen: true },
  });
  await loaded();
  expect(screen.getByText(/Went elsewhere/)).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Book visit or job" })).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Reopen request" }));
  await waitFor(() => expect(serviceRequests.reopen).toHaveBeenCalledWith("r1", 3));
});

test("SR-FR-22 shows one timeline across the request and its records", async () => {
  show(detail, {
    timeline: vi.fn().mockResolvedValue({
      items: [
        {
          at: "2026-12-11T01:00:00Z",
          recordType: "QUOTE",
          eventType: "STAGE_CHANGED",
          actorName: "Jay Example",
          recordLabel: "QU-0023",
        },
        {
          at: "2026-12-11T00:00:00Z",
          recordType: "REQUEST",
          eventType: "CREATED",
          actorName: null,
          recordLabel: null,
        },
      ],
      truncated: false,
    }),
  });
  expect(await screen.findByText("Stage changed · Xero quote QU-0023")).toBeInTheDocument();
  expect(screen.getByText("Created")).toBeInTheDocument();
});

test("SR-FR-25 lists the customer's other requests and opens one", async () => {
  const { onOpenRequest } = show({
    ...detail,
    customerHistory: [
      {
        id: "r0",
        reference: "SR-0000",
        status: "CLOSED",
        issueDescription: "Annual service",
        createdAt: "2026-11-01T00:00:00Z",
      },
    ],
  });
  fireEvent.click(await screen.findByRole("link", { name: "SR-0000" }));
  expect(onOpenRequest).toHaveBeenCalledWith("r0");
});

test("SR-FR-07 opens the existing creation flow for the selected accepted quote", async () => {
  const quote = {
    id: "q1",
    quoteNumber: "QU-0039",
    xeroStatus: "ACCEPTED",
    stage: "TO_SCHEDULE",
    expiryDate: null,
    expired: false,
    followUpDate: null,
    owner: null,
    total: null,
    currency: null,
    xeroUrl: null,
  };
  const { raw } = show({
    ...detail,
    summary: { ...summary, status: "JOB_TO_CREATE", nextAction: "CREATE_JOB" },
    quotes: [quote, { ...quote, id: "q2", quoteNumber: "QU-0040" }],
  });
  fireEvent.click(await screen.findByRole("button", { name: "Create vWork job for QU-0040" }));
  await waitFor(() =>
    expect(raw.listJobTemplates).toHaveBeenCalledWith("a", "q2", expect.any(AbortSignal)),
  );
  expect(await screen.findByRole("heading", { name: "Create vWork job" })).toBeInTheDocument();
});

test("SR-FR-07 does not offer creation when the quote action is not allowed", async () => {
  const quote = {
    id: "q1",
    quoteNumber: "QU-0039",
    xeroStatus: "ACCEPTED",
    stage: "TO_SCHEDULE",
    expiryDate: null,
    expired: false,
    followUpDate: null,
    owner: null,
    total: null,
    currency: null,
    xeroUrl: null,
  };
  const { raw } = show({
    ...detail,
    summary: { ...summary, status: "JOB_TO_CREATE", nextAction: "CREATE_JOB" },
    quotes: [quote],
  });
  raw.workItem.mockResolvedValue({ allowedActions: [] });
  await waitFor(() => expect(raw.workItem).toHaveBeenCalled());
  expect(screen.queryByRole("button", { name: /Create vWork job for/ })).not.toBeInTheDocument();
});

test("DEF-010 confirms before deleting, then reports the deletion", async () => {
  const { serviceRequests, onDeleted } = show();
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Delete request" }));
  const dialog = await screen.findByRole("dialog", { name: "Delete SR-0001" });
  const confirm = await within(dialog).findByRole("button", { name: "Delete request" });
  expect(serviceRequests.remove).not.toHaveBeenCalled();
  expect(within(dialog).getByRole("button", { name: "Cancel" })).toHaveFocus();
  fireEvent.click(confirm);
  await waitFor(() => expect(onDeleted).toHaveBeenCalledWith("SR-0001"));
  expect(serviceRequests.remove).toHaveBeenCalledWith("r1", 3);
});

test("DEF-010 cancelling the confirmation deletes nothing", async () => {
  const { serviceRequests, onDeleted } = show();
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Delete request" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  expect(serviceRequests.remove).not.toHaveBeenCalled();
  expect(onDeleted).not.toHaveBeenCalled();
});

test("DEF-010 explains why a request cannot be deleted and offers no delete", async () => {
  const { serviceRequests } = show(detail, {
    deletion: vi.fn().mockResolvedValue({
      reference: "SR-0001",
      version: 3,
      deletable: false,
      blockers: ["1 Xero quote is linked."],
    }),
  });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Delete request" }));
  const dialog = await screen.findByRole("dialog");
  expect(await within(dialog).findByText("1 Xero quote is linked.")).toBeInTheDocument();
  expect(within(dialog).queryByRole("button", { name: "Delete request" })).not.toBeInTheDocument();
  expect(serviceRequests.remove).not.toHaveBeenCalled();
});

test("DEF-010 keeps the dialog open with the error when the server refuses", async () => {
  const { serviceRequests, onDeleted } = show(detail, {
    remove: vi.fn().mockRejectedValue(new ApiError(409, "SERVICE_REQUEST_CHANGED")),
  });
  await loaded();
  fireEvent.click(screen.getByRole("button", { name: "Delete request" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(await within(dialog).findByRole("button", { name: "Delete request" }));
  expect(await within(dialog).findByRole("alert")).toHaveTextContent("This request changed");
  await waitFor(() => expect(serviceRequests.deletion).toHaveBeenCalledTimes(2));
  expect(onDeleted).not.toHaveBeenCalled();
});

test("DEF-010 offers no delete without the permission", async () => {
  show({ ...detail, capabilities: { ...detail.capabilities, delete: false } });
  await loaded();
  expect(screen.queryByRole("button", { name: "Delete request" })).not.toBeInTheDocument();
});

const linkedQuote = {
  id: "q1",
  quoteNumber: "QU-0023",
  xeroStatus: "SENT",
  stage: "QUOTE_SENT",
  expiryDate: null,
  expired: false,
  followUpDate: null,
  owner: null,
  total: "1200.00",
  currency: "NZD",
  xeroUrl: "https://go.xero.com/app/quotes/edit/x1",
};
const invoicedJob = {
  id: "j1",
  vworkJobId: "8001",
  reference: "104",
  vworkStatus: "completed",
  invoicingStatus: "INVOICE_CREATED",
  scheduled: true,
  workerName: "Jay Example",
  invoiceNumber: "INV-7",
  invoiceStatus: "DRAFT",
  invoiceUrl: "https://go.xero.com/app/invoicing/edit/i1",
};

test("DEF-012 the quote on a request opens in Xero for editing", async () => {
  show({ ...detail, quotes: [linkedQuote] });
  await loaded();
  const link = screen.getByRole("link", { name: /Edit in Xero.*quote QU-0023/ });
  expect(link).toHaveAttribute("href", linkedQuote.xeroUrl);
  expect(link).toHaveAttribute("target", "_blank");
  expect(screen.queryByRole("link", { name: /View in Xero/ })).not.toBeInTheDocument();
});

test("QUOTE-UER-04 a removed quote can be unlinked from request history", async () => {
  show({ ...detail, quotes: [{ ...linkedQuote, removed: true }] });
  await loaded();
  expect(screen.getByText("Removed from dashboard")).toBeInTheDocument();
  expect(screen.queryByRole("link", { name: "Open quote QU-0023" })).not.toBeInTheDocument();
  openQuoteMenu();
  expect(
    screen.getByRole("button", { name: "Remove quote QU-0023 from request" }),
  ).toBeInTheDocument();
});

const openQuoteMenu = () =>
  fireEvent.click(screen.getByRole("button", { name: "More actions for quote QU-0023" }));

test("QUI-08 keeps removal behind the quote's actions menu", async () => {
  show({ ...detail, quotes: [{ ...linkedQuote, xeroStatus: "DRAFT" }] });
  await loaded();
  expect(screen.queryByRole("button", { name: /Remove quote/ })).not.toBeInTheDocument();
  expect(screen.getByRole("link", { name: "View quote QU-0023" })).toBeInTheDocument();
  expect(screen.getByRole("link", { name: /Edit in Xero.*quote QU-0023/ })).toBeInTheDocument();
  openQuoteMenu();
  const remove = screen.getByRole("button", { name: "Remove quote QU-0023 from request" });
  expect(remove).toHaveTextContent("Remove Quote");
  expect(remove).toHaveClass("destructive");
});

test.each([
  ["Replace the unit.\nCommission it.", "Replace the unit. Commission it."],
  ["", "No description provided."],
  [null, "Description not yet synced from Xero."],
])(
  "QUI-07 shows the quote's description in place of its amount: %j",
  async (description, shown) => {
    show({
      ...detail,
      quotes: [{ ...linkedQuote, total: "266.80", currency: "NZD", description }],
    });
    await loaded();
    const card = screen.getByRole("region", { name: "Quotes" });
    expect(card).toHaveTextContent(shown);
    expect(card).not.toHaveTextContent("266.80");
  },
);

test("QUI-07 offers Show more only for a description that is cut off", async () => {
  const height = vi.spyOn(HTMLElement.prototype, "scrollHeight", "get").mockReturnValue(200);
  show({ ...detail, quotes: [{ ...linkedQuote, description: "A long scope of work" }] });
  await loaded();
  const more = screen.getByRole("button", { name: /Show more.*QU-0023/ });
  expect(more).toHaveAttribute("aria-expanded", "false");
  fireEvent.click(more);
  expect(screen.getByRole("button", { name: /Show less.*QU-0023/ })).toHaveAttribute(
    "aria-expanded",
    "true",
  );
  height.mockRestore();
});

test("SR-FR-09 offers no quote removal without the permission", async () => {
  show({
    ...detail,
    quotes: [linkedQuote],
    capabilities: { ...detail.capabilities, unlink: false },
  });
  await loaded();
  expect(
    screen.queryByRole("button", { name: "More actions for quote QU-0023" }),
  ).not.toBeInTheDocument();
});

test("SR-FR-09 confirms before removing a quote, then refreshes the request", async () => {
  const { serviceRequests } = show({ ...detail, quotes: [linkedQuote] });
  await loaded();
  const remove = () => {
    openQuoteMenu();
    fireEvent.click(screen.getByRole("button", { name: "Remove quote QU-0023 from request" }));
  };

  remove();
  const dialog = screen.getByRole("dialog", { name: "Remove quote QU-0023" });
  expect(dialog).toHaveAccessibleDescription(/removes the link.*SR-0001.*not deleted in Xero/);
  fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  expect(serviceRequests.unlink).not.toHaveBeenCalled();

  const reads = vi.mocked(serviceRequests.get).mock.calls.length;
  remove();
  fireEvent.click(screen.getByRole("button", { name: "Remove Quote" }));
  expect(await screen.findByText("Removed quote QU-0023 from the request.")).toBeInTheDocument();
  expect(serviceRequests.unlink).toHaveBeenCalledWith("r1", 3, "QUOTE", "q1");
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  await waitFor(() =>
    expect(vi.mocked(serviceRequests.get).mock.calls.length).toBeGreaterThan(reads),
  );
});

test("SR-FR-09 keeps the dialog open and explains a failed quote removal", async () => {
  show(
    { ...detail, quotes: [linkedQuote] },
    { unlink: vi.fn().mockRejectedValue(new ApiError(409, "SERVICE_REQUEST_CHANGED")) },
  );
  await loaded();
  openQuoteMenu();
  fireEvent.click(screen.getByRole("button", { name: "Remove quote QU-0023 from request" }));
  const dialog = screen.getByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Remove Quote" }));
  expect(await within(dialog).findByRole("alert")).toBeInTheDocument();
  expect(within(dialog).getByRole("button", { name: "Remove Quote" })).toBeEnabled();
});

test("DEF-011 the invoice on a request links to Xero when the server gives a link", async () => {
  show({ ...detail, jobs: [invoicedJob] });
  await loaded();
  const link = screen.getByRole("link", { name: /Edit in Xero.*invoice INV-7/ });
  expect(link).toHaveAttribute("href", invoicedJob.invoiceUrl);
  expect(link).toHaveAttribute("target", "_blank");
});

test("DEF-011 shows the invoice number without a link when the server gives none", async () => {
  show({ ...detail, jobs: [{ ...invoicedJob, invoiceUrl: null }] });
  await loaded();
  expect(screen.getByText(/INV-7/)).toBeInTheDocument();
  expect(screen.queryByRole("link", { name: /Xero/ })).not.toBeInTheDocument();
});

test("DEF-021 displays the current progress stage on the request detail", async () => {
  show({ ...detail, summary: { ...detail.summary, status: "JOB_TO_SCHEDULE" } });
  await loaded();
  const progress = screen.getByRole("list", { name: "Request progress" });
  expect(within(progress).getByText("Job").closest("li")).toHaveAttribute("aria-current", "step");
  expect(screen.getByText("Job to schedule")).toBeInTheDocument();
});

test("QV-01 offers View and Edit on a draft quote only with Quotes write access", async () => {
  show({ ...detail, quotes: [{ ...linkedQuote, xeroStatus: "DRAFT" }] });
  await loaded();
  expect(screen.getByRole("link", { name: "View quote QU-0023" })).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Edit quote QU-0023" })).not.toBeInTheDocument();
  expect(screen.queryByRole("heading", { name: "Quote details" })).not.toBeInTheDocument();
});

test("QV-01 an accepted quote is view only", async () => {
  show({ ...detail, quotes: [{ ...linkedQuote, xeroStatus: "ACCEPTED" }] });
  await loaded();
  expect(screen.getByRole("link", { name: "View quote QU-0023" })).toBeInTheDocument();
  expect(screen.queryByRole("link", { name: /Edit in Xero.*quote/ })).not.toBeInTheDocument();
});

const preparation = {
  entryId: "v1",
  visitStartsAt: "2026-12-11T00:00:00Z",
  lines: [{ description: "Captured on site", quantity: 1, unitAmount: null }],
  version: 0,
};

test("QV-02 before a quote, visit details open on their own view and not on the request", async () => {
  show({ ...detail, quotePreparations: [preparation] });
  await loaded();
  expect(screen.queryByText("Captured on site")).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Edit quote details" }));
  expect(await screen.findByText("Captured on site")).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: /Back to SR-0001/ }));
  expect(await screen.findByRole("button", { name: "Edit quote details" })).toBeInTheDocument();
});

test("QV-05 details of a quoted request are not edited from the request", async () => {
  show({ ...detail, quotePreparations: [{ ...preparation, quoted: true }] });
  await loaded();
  expect(screen.queryByRole("button", { name: "Edit quote details" })).not.toBeInTheDocument();
});

test("SR-NA-05 keeps one booking control, secondary when another step is next", async () => {
  const booked = {
    ...detail,
    summary: {
      ...summary,
      status: "ASSESSMENT_SCHEDULED" as const,
      nextAction: "COMPLETE_VISIT" as const,
    },
  };
  show(booked);
  expect(await screen.findByRole("button", { name: "Book visit or job" })).not.toHaveClass(
    "primary",
  );
});
