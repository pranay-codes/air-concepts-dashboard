import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import { ApiError } from "../api/client";
import type { DraftQuoteState, RequestDetail } from "./contracts";
import { ServiceRequestDetail } from "./ServiceRequestDetail";
import { detail, director, entityA, fakeApi } from "./testData";

const ready: DraftQuoteState = {
  canCreate: true,
  blockedReason: null,
  progress: "NONE",
  errorCode: null,
  confirmationRequired: false,
  defaultExpiryDate: "2027-01-01",
};

function show(
  state: Partial<DraftQuoteState> | null,
  overrides: Record<string, unknown> = {},
  readOnly = false,
  templates?: { id: string; name: string; isDefault: boolean }[],
) {
  const value: RequestDetail = {
    ...detail,
    draftQuote: state === null ? null : { ...ready, ...state },
  };
  const createDraftQuote = vi.fn().mockResolvedValue(value);
  const fake = fakeApi({
    get: vi.fn().mockResolvedValue(value),
    createDraftQuote,
    ...overrides,
  });
  const onDirty = vi.fn();
  if (templates)
    (fake.raw as Record<string, unknown>).scheduleVworkTemplates = vi
      .fn()
      .mockResolvedValue(templates);
  render(
    <ServiceRequestDetail
      api={fake.api}
      profile={director}
      entities={[entityA]}
      requestId="r1"
      readOnly={readOnly}
      onDirty={onDirty}
      onAccessDenied={vi.fn()}
      onBack={vi.fn()}
      onDeleted={vi.fn()}
      onOpenQuote={vi.fn()}
      onOpenVworkJob={vi.fn()}
      onOpenSchedule={vi.fn()}
      onBookVisit={vi.fn()}
      onOpenRequest={vi.fn()}
    />,
  );
  return { ...fake, onDirty };
}

const loaded = () => screen.findByRole("heading", { level: 1, name: /SR-0001/ });
const openButton = () => screen.queryByRole("button", { name: "Create draft quote" });
/** Opens the form and waits for the vWork templates to finish loading, as a person would before submitting. */
async function open() {
  fireEvent.click(openButton()!);
  await waitFor(() =>
    expect(screen.queryByText("Loading vWork templates…")).not.toBeInTheDocument(),
  );
}
const submit = () =>
  fireEvent.click(screen.getAllByRole("button", { name: "Create draft quote" }).at(-1)!);
function fill(description: string, quantity: string, price: string) {
  fireEvent.change(screen.getByLabelText(/^Description/), { target: { value: description } });
  fireEvent.change(screen.getByLabelText(/^Quantity/), { target: { value: quantity } });
  fireEvent.change(screen.getByLabelText(/^Unit price/), { target: { value: price } });
}

afterEach(() => vi.restoreAllMocks());

test("DEF-096 creates a draft quote with priced lines and the default expiry", async () => {
  const { serviceRequests } = show({});
  await loaded();
  await open();
  expect(screen.getByLabelText("Expiry date")).toHaveValue("2027-01-01");
  fill(" Supply heat pump ", "2", "150.50");
  expect(screen.getByText(/Subtotal excl\. GST: NZD\s301\.00/)).toBeInTheDocument();
  submit();
  await waitFor(() =>
    expect(serviceRequests.createDraftQuote).toHaveBeenCalledWith("r1", {
      operationId: expect.any(String),
      version: 3,
      expiryDate: "2027-01-01",
      lines: [{ description: "Supply heat pump", quantity: 2, unitAmount: 150.5 }],
      confirmNoQuoteInXero: false,
    }),
  );
  expect(await screen.findByText("Draft quote created in Xero.")).toBeInTheDocument();
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
});

test("DEF-096 sends nothing until every line is valid", async () => {
  const { serviceRequests } = show({});
  await loaded();
  await open();
  fill("", "0", "1.234");
  submit();
  expect(screen.getByText("Enter a description.")).toBeInTheDocument();
  expect(screen.getByText(/Enter a quantity above 0/)).toBeInTheDocument();
  expect(screen.getByText(/Enter a price of 0 or more/)).toBeInTheDocument();
  expect(serviceRequests.createDraftQuote).not.toHaveBeenCalled();
});

test("DEF-096 adds and removes lines and asks before discarding them", async () => {
  show({});
  await loaded();
  await open();
  fireEvent.click(screen.getByRole("button", { name: "Add line item" }));
  expect(screen.getAllByLabelText(/^Description/)).toHaveLength(2);
  fireEvent.click(screen.getByRole("button", { name: "Actions for line 2" }));
  fireEvent.click(screen.getByRole("button", { name: "Remove line 2" }));
  expect(screen.getAllByLabelText(/^Description/)).toHaveLength(1);
  const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
  fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
  expect(confirm).toHaveBeenCalledWith("Discard this draft quote?");
  expect(screen.getByRole("dialog")).toBeInTheDocument();
});

test("DEF-096 reuses the same key only when the server never answered", async () => {
  const createDraftQuote = vi
    .fn()
    .mockRejectedValueOnce(new ApiError(0, "REQUEST_FAILED"))
    .mockRejectedValueOnce(new ApiError(409, "XERO_QUOTE_REJECTED"))
    .mockRejectedValueOnce(new ApiError(409, "XERO_QUOTE_REJECTED"));
  show({}, { createDraftQuote });
  await loaded();
  await open();
  fill("Heat pump", "1", "10");
  for (let attempt = 1; attempt <= 3; attempt++) {
    submit();
    await waitFor(() => expect(createDraftQuote).toHaveBeenCalledTimes(attempt));
    await screen.findByRole("alert");
  }
  const keys = createDraftQuote.mock.calls.map((call) => call[1].operationId);
  expect(keys[1]).toBe(keys[0]);
  expect(keys[2]).not.toBe(keys[1]);
});

test("DEF-096 shows a failed automatic draft and offers to create it", async () => {
  show({ progress: "FAILED", errorCode: "XERO_QUOTE_REJECTED" });
  await loaded();
  expect(screen.getByText(/The draft quote was not created\. Xero rejected/)).toBeInTheDocument();
  expect(openButton()).toBeEnabled();
});

test("DEF-096 needs confirmation after an unconfirmed attempt", async () => {
  const { serviceRequests } = show({ progress: "UNCONFIRMED", confirmationRequired: true });
  await loaded();
  await open();
  fill("Heat pump", "1", "10");
  submit();
  expect(screen.getByRole("alert")).toHaveTextContent("Confirm that you checked Xero");
  expect(serviceRequests.createDraftQuote).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("checkbox", { name: /I checked Xero/ }));
  submit();
  await waitFor(() =>
    expect(serviceRequests.createDraftQuote).toHaveBeenCalledWith(
      "r1",
      expect.objectContaining({ confirmNoQuoteInXero: true }),
    ),
  );
});

test("DEF-096 explains why creating is blocked", async () => {
  show({ blockedReason: "Link a Xero contact to this request before creating a quote." });
  await loaded();
  expect(openButton()).toBeDisabled();
  expect(openButton()).toHaveAccessibleDescription(/Link a Xero contact/);
});

test.each([
  ["the person cannot write quotes", { canCreate: false }],
  ["quotes are not visible to the person", null],
])("DEF-096 offers nothing when %s", async (_name, state) => {
  show(state);
  await loaded();
  expect(openButton()).not.toBeInTheDocument();
});

test("DEF-096 offers it to someone with Quotes write who cannot edit requests", async () => {
  show({}, {}, true);
  await loaded();
  expect(openButton()).toBeEnabled();
  expect(screen.queryByRole("button", { name: "Edit request" })).not.toBeInTheDocument();
});

test("QP-03 prefills each visit's lines, marks what is missing and names the visits", async () => {
  const visit = (entryId: string, description: string, unitAmount: number | null) => ({
    entryId,
    visitStartsAt: "2026-12-10T21:00:00Z",
    version: 0,
    lines: [{ description, quantity: 1, unitAmount }],
  });
  const value: RequestDetail = {
    ...detail,
    draftQuote: { ...ready, salesTaxRate: 15 },
    quotePreparations: [visit("v1", "First\n\nwith paragraphs", 100), visit("v2", "Second", null)],
  };
  const { serviceRequests } = show({}, { get: vi.fn().mockResolvedValue(value) });
  await loaded();
  await open();
  const descriptions = screen.getAllByRole("textbox", { name: /^Description/ });
  expect(descriptions.map((field) => (field as HTMLTextAreaElement).value)).toEqual([
    "First\n\nwith paragraphs",
    "Second",
  ]);
  expect(screen.getByText(/1 line needs a description, quantity or price/)).toBeInTheDocument();
  submit();
  expect(serviceRequests.createDraftQuote).not.toHaveBeenCalled();
  const prices = screen.getAllByRole("textbox", { name: /^Unit price/ });
  fireEvent.change(prices[1]!, { target: { value: "50" } });
  expect(screen.getByText(/Total incl\. GST: NZD\s172\.50/)).toBeInTheDocument();
  submit();
  await waitFor(() =>
    expect(serviceRequests.createDraftQuote).toHaveBeenCalledWith(
      "r1",
      expect.objectContaining({ preparationEntryIds: ["v1", "v2"] }),
    ),
  );
});

const jobTypes = [
  { id: "4821", name: "Heat pump install", isDefault: true },
  { id: "4822", name: "Service call", isDefault: false },
];

test("DEF-097 offers the vWork templates and sends the one chosen", async () => {
  const { serviceRequests, raw } = show({}, {}, false, jobTypes);
  await loaded();
  await open();
  const select = await screen.findByLabelText("vWork job template");
  expect((raw as Record<string, unknown>).scheduleVworkTemplates).toHaveBeenCalledWith(
    "a",
    expect.anything(),
  );
  expect(
    await screen.findByRole("option", { name: "Heat pump install (default)" }),
  ).toBeInTheDocument();
  fireEvent.change(select, { target: { value: "4822" } });
  fill("Supply", "1", "10");
  submit();
  await waitFor(() =>
    expect(serviceRequests.createDraftQuote).toHaveBeenCalledWith(
      "r1",
      expect.objectContaining({ vworkTemplateRef: "4822" }),
    ),
  );
});

test("DEF-097 fills in the template chosen on the appointment, which can be changed", async () => {
  const { serviceRequests } = show({ suggestedVworkTemplateRef: "4821" }, {}, false, jobTypes);
  await loaded();
  await open();
  const select = await screen.findByLabelText("vWork job template");
  await screen.findByRole("option", { name: "Service call" });
  expect(select).toHaveValue("4821");
  fill("Supply", "1", "10");
  submit();
  await waitFor(() =>
    expect(serviceRequests.createDraftQuote).toHaveBeenCalledWith(
      "r1",
      expect.objectContaining({ vworkTemplateRef: "4821" }),
    ),
  );
});

test("DEF-097 requires a template when some are available, as Scheduling does", async () => {
  const { serviceRequests } = show({}, {}, false, jobTypes);
  await loaded();
  await open();
  await screen.findByRole("option", { name: "Service call" });
  fill("Supply", "1", "10");
  submit();
  expect(
    await screen.findByText("Choose a vWork job template before creating the quote."),
  ).toBeInTheDocument();
  expect(serviceRequests.createDraftQuote).not.toHaveBeenCalled();
});

test("DEF-097 does not offer a suggested template that is no longer available", async () => {
  show({ suggestedVworkTemplateRef: "9999" }, {}, false, jobTypes);
  await loaded();
  await open();
  const select = await screen.findByLabelText("vWork job template");
  await screen.findByRole("option", { name: "Service call" });
  expect(select).toHaveValue("");
});

test("DEF-097 still creates the quote when templates cannot be loaded", async () => {
  const { serviceRequests } = show({});
  await loaded();
  await open();
  expect(await screen.findByText(/Templates could not be loaded/)).toBeInTheDocument();
  fill("Supply", "1", "10");
  submit();
  await waitFor(() => expect(serviceRequests.createDraftQuote).toHaveBeenCalled());
  expect(vi.mocked(serviceRequests.createDraftQuote).mock.calls[0]?.[1]).not.toHaveProperty(
    "vworkTemplateRef",
  );
});

test("DEF-097 says what the automatic vWork job will lack from the request", async () => {
  show({ jobReadiness: ["SITE_ADDRESS", "PHONE"] });
  await loaded();
  await open();
  expect(await screen.findByText(/cannot be created automatically/)).toHaveTextContent(
    /physical site address.*phone or mobile/,
  );
});
