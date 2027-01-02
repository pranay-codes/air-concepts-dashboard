import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import type { Profile } from "../api/contracts";
import { ServiceRequestForm } from "./ServiceRequestForm";
import { ServiceRequests } from "./ServiceRequests";
import { detail, director, entityA, entityB, fakeApi, standard, summary } from "./testData";

function show(
  api: ReturnType<typeof fakeApi>["api"],
  profile: Profile = director,
  entity: typeof entityA | null = entityA,
  readOnly = false,
) {
  const onDirty = vi.fn();
  render(
    <ServiceRequests
      readOnly={readOnly}
      api={api}
      profile={profile}
      entity={entity}
      entities={[entityA, entityB]}
      onDirty={onDirty}
      onAccessDenied={vi.fn()}
      onOpenQuote={vi.fn()}
      onOpenVworkJob={vi.fn()}
      onOpenSchedule={vi.fn()}
      onBookVisit={vi.fn()}
    />,
  );
  return { onDirty };
}

afterEach(() => vi.restoreAllMocks());

test("DEF-087 read-only request access hides modifying actions", async () => {
  const { api } = fakeApi();
  show(api, { ...director, role: "FINANCIAL_ADMIN" }, entityA, true);
  fireEvent.click(await screen.findByRole("link", { name: "Open SR-0001" }));
  await screen.findByRole("heading", { name: /SR-0001/ });
  for (const label of [
    /book assessment/i,
    /link a record/i,
    /edit request/i,
    /close request/i,
    /delete request/i,
  ])
    expect(screen.queryByRole("button", { name: label })).not.toBeInTheDocument();
});

const fill = (label: string | RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });

function fillRequired() {
  fill("Customer name", "Kiwi Cafe");
  fill("Mobile", "021 000 000");
  fill("Site address", "1 Queen Street");
  fill("Reported issue", "Heat pump not cooling");
}

test("SR-FR-20 lists each request with its status, next action and who has it", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  expect(await screen.findByRole("link", { name: "Open SR-0001" })).toBeInTheDocument();
  expect(screen.getByText("Kiwi Cafe")).toBeInTheDocument();
  expect(screen.getByText("Book a visit or job")).toBeInTheDocument();
  expect(screen.getByText("Jay Example")).toBeInTheDocument();
  expect(serviceRequests.list).toHaveBeenCalledWith(
    {
      entityId: "a",
      filter: "OPEN",
      status: "",
      search: "",
      page: 1,
      sort: "WAITING",
      direction: "DESC",
    },
    expect.anything(),
  );
});

test("SR-FR-21 filters by what needs attention and says when nothing matches", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  await screen.findByRole("link", { name: "Open SR-0001" });
  serviceRequests.list.mockResolvedValue({
    items: [],
    page: 1,
    more: false,
    counts: { open: 1, needsMe: 0, unassigned: 0, overdue: 0 },
  });
  fireEvent.click(screen.getByRole("button", { name: /Unassigned/ }));
  expect(await screen.findByText(/No requests match/)).toBeInTheDocument();
  expect(serviceRequests.list).toHaveBeenLastCalledWith(
    expect.objectContaining({ filter: "UNASSIGNED" }),
    expect.anything(),
  );
});

test("SR-FR-01 creates a request with a client ID, so a retry cannot duplicate it", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.save.mockRejectedValueOnce(new Error("offline"));
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await screen.findByRole("alert");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalledTimes(2));
  const [first, second] = serviceRequests.save.mock.calls;
  expect(first?.[0]).toBe(second?.[0]);
  expect(first?.[1]).toMatchObject({ entityId: "a", customerName: "Kiwi Cafe", version: -1 });
});

test("QUOTE-UER-01 creates a request for the selected quote and retries linking without creating another", async () => {
  const { api, serviceRequests } = fakeApi({
    recordLink: vi.fn().mockResolvedValue({
      recordId: "q1",
      externalId: "q1",
      type: "QUOTE",
      requestId: null,
      reference: null,
      customerName: "Kiwi Cafe",
      canLink: true,
    }),
  });
  serviceRequests.link.mockRejectedValueOnce(new Error("offline"));
  render(
    <ServiceRequestForm
      api={api}
      entities={[entityA]}
      entityId="a"
      quoteSource={{ id: "q1", customerName: "Kiwi Cafe" }}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("service request was created");
  fireEvent.click(screen.getByRole("button", { name: "Retry linking quote" }));
  await waitFor(() => expect(serviceRequests.link).toHaveBeenCalledTimes(2));
  expect(serviceRequests.save).toHaveBeenCalledTimes(1);
  expect(serviceRequests.link).toHaveBeenLastCalledWith("r1", 3, "QUOTE", "q1");
});

test("SR-FR-01 does not send a request with required fields missing", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText("Enter the customer name.")).toBeInTheDocument();
  expect(screen.getByLabelText("Customer name")).toHaveAttribute("aria-invalid", "true");
  expect(serviceRequests.save).not.toHaveBeenCalled();
});

test("SR-FR-01 sends the contact name, email, phone and mobile separately", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fill("Contact name (optional)", "Jo");
  fill("Email", "jo@example.invalid");
  fill("Phone", "09 000 0000");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
  expect(serviceRequests.save.mock.calls[0]?.[1]).toMatchObject({
    contactDetails: "",
    contactFields: {
      name: "Jo",
      email: "jo@example.invalid",
      phone: "09 000 0000",
      mobile: "021 000 000",
    },
  });
});

test("SR-FR-01 needs an email, phone or mobile, and a usable email", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fill("Mobile", "");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText("Enter an email, phone or mobile number.")).toBeInTheDocument();
  fill("Email", "jo at example");
  expect(screen.getByText("Enter a valid email address.")).toBeInTheDocument();
  expect(screen.getByLabelText("Email")).toHaveAttribute("aria-invalid", "true");
  expect(serviceRequests.save).not.toHaveBeenCalled();
});

test("SR-FR-01 editing an older request keeps its contact text until fields are filled", async () => {
  const { api, serviceRequests } = fakeApi();
  render(
    <ServiceRequestForm
      api={api}
      entities={[entityA]}
      entityId="a"
      existing={detail}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  expect(screen.getByText(/Jo, 021 000 000/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
  expect(serviceRequests.save.mock.calls[0]?.[1]).toMatchObject({
    contactDetails: "Jo, 021 000 000",
    contactFields: { name: "", email: "", phone: "", mobile: "" },
  });
});

test("SR-FR-11 warns about a likely duplicate without blocking the save", async () => {
  const { api, serviceRequests } = fakeApi({
    duplicates: vi.fn().mockResolvedValue([
      {
        id: "old",
        reference: "SR-0009",
        customerName: "Kiwi Cafe",
        siteAddress: "1 Queen Street",
        status: "QUOTE_OUT",
      },
    ]),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  expect(await screen.findByText(/SR-0009/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
});

test("closing the form with typed details asks first", async () => {
  const { api } = fakeApi();
  const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fill("Customer name", "Kiwi Cafe");
  fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
  expect(confirm).toHaveBeenCalled();
  expect(within(screen.getByRole("dialog")).getByLabelText("Customer name")).toHaveValue(
    "Kiwi Cafe",
  );
});

test("DEF-087 a Standard User with request write access is offered request creation", async () => {
  const { api } = fakeApi();
  show(api, standard);
  await screen.findByRole("link", { name: "Open SR-0001" });
  expect(screen.getByRole("button", { name: "New Request" })).toBeInTheDocument();
});

test("a failed load offers a retry", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.list.mockRejectedValueOnce(new Error("down"));
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "Retry requests" }));
  expect(await screen.findByRole("link", { name: "Open SR-0001" })).toBeInTheDocument();
});

test("SR-FR-02 choosing a Xero contact fills editable customer and site fields", async () => {
  const { api, raw } = fakeApi();
  Object.assign(raw, {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c1", name: "Kiwi Cafe Ltd" }]),
    resolveScheduleContact: vi.fn().mockResolvedValue({
      id: "c1",
      entityId: "a",
      name: "Kiwi Cafe Ltd",
      contactDetails: "Jo\njo@example.invalid\n09 000 0000\n021 000 000",
      contactName: "Jo",
      email: "jo@example.invalid",
      phone: "09 000 0000",
      mobile: "021 000 000",
      streetAddress: "9 Contact Road",
      postalAddress: "PO Box 1",
    }),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  const search = screen.getByRole("combobox", { name: "Search Xero contacts (optional)" });
  fireEvent.focus(search);
  fireEvent.change(search, { target: { value: "Kiwi" } });
  fireEvent.click(await screen.findByRole("option", { name: "Kiwi Cafe Ltd" }));
  await waitFor(() => expect(screen.getByLabelText("Customer name")).toHaveValue("Kiwi Cafe Ltd"));
  expect(screen.getByLabelText("Contact name (optional)")).toHaveValue("Jo");
  expect(screen.getByLabelText("Email")).toHaveValue("jo@example.invalid");
  expect(screen.getByLabelText("Phone")).toHaveValue("09 000 0000");
  expect(screen.getByLabelText("Mobile")).toHaveValue("021 000 000");
  expect(screen.getByLabelText("Site address")).toHaveValue("9 Contact Road");
  fill("Site address", "Unit 2, 9 Contact Road");
  expect(screen.getByLabelText("Site address")).toHaveValue("Unit 2, 9 Contact Road");
});

test("DEF-085 the site address can be copied from the contact's billing address", async () => {
  const { api, raw } = fakeApi();
  Object.assign(raw, {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c1", name: "Kiwi Cafe Ltd" }]),
    resolveScheduleContact: vi.fn().mockResolvedValue({
      id: "c1",
      entityId: "a",
      name: "Kiwi Cafe Ltd",
      contactDetails: "Jo",
      contactName: "Jo",
      email: "jo@example.invalid",
      phone: "",
      mobile: "",
      streetAddress: "9 Contact Road",
      postalAddress: "4 Billing Street",
    }),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  const same = () => screen.getByLabelText("Site address is the same as billing address");
  expect(same()).toBeEnabled();
  const search = screen.getByRole("combobox", { name: "Search Xero contacts (optional)" });
  fireEvent.focus(search);
  fireEvent.change(search, { target: { value: "Kiwi" } });
  fireEvent.click(await screen.findByRole("option", { name: "Kiwi Cafe Ltd" }));
  await waitFor(() => expect(same()).toBeEnabled());
  fireEvent.click(same());
  await waitFor(() =>
    expect(screen.getByLabelText("Site address")).toHaveValue("4 Billing Street"),
  );
  expect(screen.getByLabelText("Site address")).toHaveAttribute("readonly");
  fireEvent.click(same());
  expect(screen.getByLabelText("Site address")).not.toHaveAttribute("readonly");
});

test("SR-BILL-01 the same-as-billing box is always available and copies the typed site address into billing", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  const same = () => screen.getByLabelText("Site address is the same as billing address");
  expect(same()).toBeEnabled();
  expect(screen.queryByText(/Link a Xero contact to copy/)).not.toBeInTheDocument();
  // No site address typed yet, so there is nothing to copy.
  fireEvent.click(same());
  expect(await screen.findByRole("alert")).toHaveTextContent("Enter the site address first.");
  expect(same()).not.toBeChecked();
  fillRequired();
  fireEvent.click(same());
  expect(screen.getByLabelText("Billing address (optional)")).toHaveValue("1 Queen Street");
  expect(screen.getByLabelText("Billing address (optional)")).toHaveAttribute("readonly");
  // The site address stays editable and billing follows it while the box is ticked.
  expect(screen.getByLabelText("Site address")).not.toHaveAttribute("readonly");
  fill("Site address", "7 King Street");
  expect(screen.getByLabelText("Billing address (optional)")).toHaveValue("7 King Street");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.resolveContact).toHaveBeenCalled());
  expect(serviceRequests.resolveContact).toHaveBeenCalledWith(expect.any(String), "7 King Street");
});

test("SR-ADDR-01 SR-ADDR-02 a chosen site address also fills a matching billing address", async () => {
  const addresses = vi.fn().mockResolvedValue(["7 King Street, Newtown, Wellington"]);
  const { api, serviceRequests } = fakeApi({ addresses });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByLabelText("Site address is the same as billing address"));
  fill("Site address", "7 king st");
  fireEvent.click(await screen.findByRole("option", { name: /7 King Street/ }));
  expect(screen.getByLabelText("Site address")).toHaveValue("7 King Street, Newtown, Wellington");
  expect(screen.getByLabelText("Billing address (optional)")).toHaveValue(
    "7 King Street, Newtown, Wellington",
  );
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() =>
    expect(serviceRequests.save).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({ siteAddress: "7 King Street, Newtown, Wellington" }),
    ),
  );
});

test("SR-BILL-02 a billing address that cannot be used blocks the request", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fill("Billing address (optional)", "x");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText("Enter a complete billing address.")).toBeInTheDocument();
  expect(serviceRequests.save).not.toHaveBeenCalled();
});

const kiwiDetails = {
  id: "c1",
  entityId: "a",
  name: "Kiwi Cafe Ltd",
  contactDetails: "",
  contactName: "",
  email: "",
  phone: "",
  mobile: "",
  streetAddress: "",
  postalAddress: "4 Billing Street",
};

test("SR-CONTACT-01 existing Xero contacts are offered while creating, and the chosen one is linked", async () => {
  const { api, raw, serviceRequests } = fakeApi();
  Object.assign(raw, {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c1", name: "Kiwi Cafe Ltd" }]),
    resolveScheduleContact: vi.fn().mockResolvedValue(kiwiDetails),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  const dialog = await screen.findByRole("dialog", { name: "Xero already has this customer" });
  expect(serviceRequests.save).not.toHaveBeenCalled();
  expect(within(dialog).getByText("Kiwi Cafe Ltd")).toBeInTheDocument();
  fireEvent.click(within(dialog).getByRole("button", { name: "Use Kiwi Cafe Ltd" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
  expect(serviceRequests.save.mock.calls[0]?.[1]).toMatchObject({
    customerName: "Kiwi Cafe",
    xeroContactId: "c1",
  });
  expect(serviceRequests.resolveContact).not.toHaveBeenCalled();
});

test("SR-CONTACT-01 a new contact can be created when none has the same name", async () => {
  const { api, raw, serviceRequests } = fakeApi();
  Object.assign(raw, {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c2", name: "Kiwi Cafe Albany" }]),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  fireEvent.click(await screen.findByRole("button", { name: "Create a new contact" }));
  await waitFor(() => expect(serviceRequests.resolveContact).toHaveBeenCalled());
  expect(serviceRequests.save.mock.calls[0]?.[1]).toMatchObject({ xeroContactId: null });
});

test("SR-CONTACT-01 an exact-name contact cannot be created again, and cancelling keeps the form", async () => {
  const { api, raw, serviceRequests } = fakeApi();
  Object.assign(raw, {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c1", name: "kiwi cafe" }]),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  const dialog = await screen.findByRole("dialog", { name: "Xero already has this customer" });
  expect(within(dialog).queryByRole("button", { name: "Create a new contact" })).toBeNull();
  fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
  expect(screen.queryByRole("dialog", { name: "Xero already has this customer" })).toBeNull();
  expect(screen.getByLabelText("Customer name")).toHaveValue("Kiwi Cafe");
  expect(serviceRequests.save).not.toHaveBeenCalled();
});

test("SR-CONTACT-01 a failed contact check does not block the request", async () => {
  const { api, raw, serviceRequests } = fakeApi();
  Object.assign(raw, { searchScheduleContacts: vi.fn().mockRejectedValue(new Error("offline")) });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
});

test("SR-CONTACT-01 an error while linking stays in the popup", async () => {
  const { api, raw, serviceRequests } = fakeApi();
  Object.assign(raw, {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c1", name: "Kiwi Cafe Ltd" }]),
    resolveScheduleContact: vi.fn().mockRejectedValue(new Error("Xero is unavailable")),
  });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  fireEvent.click(await screen.findByRole("button", { name: "Use Kiwi Cafe Ltd" }));
  expect(await screen.findByRole("alert")).toBeInTheDocument();
  expect(serviceRequests.save).not.toHaveBeenCalled();
});

const page = (items: (typeof summary)[], more = false) => ({
  items,
  page: 1,
  more,
  counts: { open: items.length, needsMe: 0, unassigned: 0, overdue: 0 },
});

const openForm = async () => {
  fireEvent.click(await screen.findByRole("button", { name: "New Request" }));
  return screen.getByRole("dialog");
};

test("SR-UX-01 marks a request that needs attention and one waiting on the user", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.list.mockResolvedValue(
    page([
      { ...summary, flags: ["OVERDUE"], actionOwner: { id: "me", name: "Me", active: true } },
      { ...summary, id: "r2", reference: "SR-0002" },
    ]),
  );
  show(api);
  const mine = (await screen.findByRole("link", { name: "Open SR-0001" })).closest("tr")!;
  expect(mine).toHaveClass("urgent");
  expect(within(mine).getByText("You")).toBeInTheDocument();
  expect(within(mine).getByText("Overdue")).toBeInTheDocument();
  expect(screen.getByRole("link", { name: "Open SR-0002" }).closest("tr")).not.toHaveClass(
    "urgent",
  );
});

test("SR-UX-02 shows the reported issue, time in status and other work", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.list.mockResolvedValue(page([{ ...summary, otherQuotes: 1, otherJobs: 2 }]));
  show(api);
  await screen.findByRole("link", { name: "Open SR-0001" });
  expect(screen.getByText("Heat pump not cooling")).toBeInTheDocument();
  expect(screen.getByText("2 days")).toBeInTheDocument();
  expect(screen.getByText("+1 quote, +2 jobs")).toBeInTheDocument();
});

test("SR-UX-03 sorts on the server from the column headers", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  await screen.findByRole("link", { name: "Open SR-0001" });
  expect(screen.getByRole("columnheader", { name: /In status/ })).toHaveAttribute(
    "aria-sort",
    "descending",
  );
  fireEvent.click(screen.getByRole("button", { name: "Customer" }));
  await waitFor(() =>
    expect(serviceRequests.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ sort: "CUSTOMER", direction: "ASC", page: 1 }),
      expect.anything(),
    ),
  );
  fireEvent.click(await screen.findByRole("button", { name: /^Customer/ }));
  await waitFor(() =>
    expect(serviceRequests.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ sort: "CUSTOMER", direction: "DESC" }),
      expect.anything(),
    ),
  );
});

test("SR-UX-04 counts the results and clears every filter at once", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  expect(await screen.findByText("1 request")).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Clear filters" })).not.toBeInTheDocument();
  fill("Search requests", "kiwi");
  fill("Status", "NEW");
  fireEvent.click(screen.getByRole("button", { name: "Clear filters" }));
  expect(screen.getByLabelText("Search requests")).toHaveValue("");
  expect(screen.getByLabelText("Status")).toHaveValue("");
  await waitFor(() =>
    expect(serviceRequests.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ filter: "OPEN", status: "", search: "" }),
      expect.anything(),
    ),
  );
});

test("SR-UX-04 says which results are shown when there are more pages", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.list.mockResolvedValue(page([summary], true));
  show(api);
  expect(await screen.findByText(/Requests 1–1/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Next page" }));
  expect(await screen.findByText(/Requests 51–51/)).toBeInTheDocument();
});

test("SR-UX-05 the next action opens the request, and Back returns focus to its row", async () => {
  const { api } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "Book a visit or job for SR-0001" }));
  fireEvent.click(await screen.findByRole("button", { name: /Back to requests/ }));
  await waitFor(() => expect(screen.getByRole("link", { name: "Open SR-0001" })).toHaveFocus());
});

test("SR-UX-07 moves focus to the first invalid field", async () => {
  const { api } = fakeApi();
  show(api);
  await openForm();
  fill("Customer name", "Kiwi Cafe");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(screen.getByLabelText("Mobile")).toHaveFocus());
});

test("SR-UX-07 reports an unusable email when the field is left", async () => {
  const { api } = fakeApi();
  show(api);
  await openForm();
  fill("Email", "jo at example");
  expect(screen.queryByText("Enter a valid email address.")).not.toBeInTheDocument();
  fireEvent.blur(screen.getByLabelText("Email"));
  expect(screen.getByText("Enter a valid email address.")).toBeInTheDocument();
});

test("SR-UX-08 asks for the entity when the list shows every entity", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api, director, null);
  await openForm();
  expect(screen.getByLabelText("Entity")).toHaveValue("");
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText("Choose the entity for this request.")).toBeInTheDocument();
  expect(serviceRequests.save).not.toHaveBeenCalled();
  fill("Entity", "b");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
  expect(serviceRequests.save.mock.calls[0]?.[1]).toMatchObject({ entityId: "b" });
});

test("SR-UX-09 a possible duplicate can be opened, after confirming the discard", async () => {
  const { api, serviceRequests } = fakeApi({
    duplicates: vi.fn().mockResolvedValue([
      {
        id: "old",
        reference: "SR-0009",
        customerName: "Kiwi Cafe",
        siteAddress: "1 Queen Street",
        status: "QUOTE_OUT",
      },
    ]),
  });
  const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
  show(api);
  await openForm();
  fillRequired();
  const other = await screen.findByRole("button", { name: "Open SR-0009" });
  fireEvent.click(other);
  expect(screen.getByRole("dialog")).toBeInTheDocument();
  confirm.mockReturnValue(true);
  fireEvent.click(other);
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  await waitFor(() => expect(serviceRequests.get).toHaveBeenCalledWith("old", expect.anything()));
});

test("SR-UX-10 names the default owner and confirms the new request", async () => {
  const { api } = fakeApi();
  show(api);
  await openForm();
  expect(
    await screen.findByRole("option", { name: "Default: Jay Example (Service Manager)" }),
  ).toBeInTheDocument();
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(
    await screen.findByText("SR-0001 created. Linked to the existing Xero contact."),
  ).toBeInTheDocument();
});

const unlinked = { ...detail, contact: null };

test("DEF-095 creating a request finds or creates the customer in Xero and says so", async () => {
  const { api, serviceRequests } = fakeApi({ save: vi.fn().mockResolvedValue(unlinked) });
  serviceRequests.resolveContact.mockResolvedValue({
    outcome: "CREATED",
    matches: [],
    contactId: "c1",
  });
  show(api);
  await openForm();
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(
    await screen.findByText("SR-0001 created. Customer created in Xero and linked."),
  ).toBeInTheDocument();
  expect(serviceRequests.save.mock.invocationCallOrder[0]).toBeLessThan(
    serviceRequests.resolveContact.mock.invocationCallOrder[0]!,
  );
  expect(serviceRequests.resolveContact).toHaveBeenCalledTimes(1);
});

test("DEF-095 a same-name Xero contact with different details is left for the user to choose", async () => {
  const { api, serviceRequests } = fakeApi({ save: vi.fn().mockResolvedValue(unlinked) });
  serviceRequests.resolveContact.mockResolvedValue({
    outcome: "MATCHES_FOUND",
    matches: [{ id: "c9", name: "Kiwi Cafe" }],
    contactId: null,
  });
  show(api);
  await openForm();
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText(/already exists with different details/)).toBeInTheDocument();
});

test("DEF-095 a Xero failure never fails the request being created", async () => {
  const { api, serviceRequests } = fakeApi({ save: vi.fn().mockResolvedValue(unlinked) });
  serviceRequests.resolveContact.mockRejectedValue(new Error("network"));
  show(api);
  await openForm();
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(
    await screen.findByText(/SR-0001 created\. The Xero contact could not be checked/),
  ).toBeInTheDocument();
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
});

test("DEF-095 a request created with a Xero contact already chosen makes no extra Xero call", async () => {
  const linked = { ...detail, contact: { id: "c1", name: "Kiwi Cafe", xeroUrl: null } };
  const { api, serviceRequests } = fakeApi({ save: vi.fn().mockResolvedValue(linked) });
  show(api);
  await openForm();
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText("SR-0001 created.")).toBeInTheDocument();
  expect(serviceRequests.resolveContact).not.toHaveBeenCalled();
});

test("SR-UX-11 warns before the tab is closed with typed details", async () => {
  const { api } = fakeApi();
  show(api);
  await openForm();
  const leave = () => {
    const event = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(event);
    return event.defaultPrevented;
  };
  expect(leave()).toBe(false);
  fill("Customer name", "Kiwi Cafe");
  expect(leave()).toBe(true);
});

test("DEF-010 deletes from the list and updates the rows and counts without a reload", async () => {
  const list = vi
    .fn()
    .mockResolvedValueOnce(page([summary]))
    .mockResolvedValue(page([]));
  const { api, serviceRequests } = fakeApi({ list });
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "Delete SR-0001" }));
  const dialog = await screen.findByRole("dialog", { name: "Delete SR-0001" });
  fireEvent.click(await within(dialog).findByRole("button", { name: "Delete request" }));
  expect(await screen.findByText("SR-0001 deleted.")).toBeInTheDocument();
  await waitFor(() =>
    expect(screen.queryByRole("link", { name: "Open SR-0001" })).not.toBeInTheDocument(),
  );
  expect(screen.getByRole("button", { name: /^Open 0/ })).toBeInTheDocument();
  expect(serviceRequests.remove).toHaveBeenCalledWith("r1", 3);
});

test("DEF-010 deleting from the request page returns to the refreshed list", async () => {
  const list = vi
    .fn()
    .mockResolvedValueOnce(page([summary]))
    .mockResolvedValue(page([]));
  const { api } = fakeApi({ list });
  show(api);
  fireEvent.click(await screen.findByRole("link", { name: "Open SR-0001" }));
  fireEvent.click(await screen.findByRole("button", { name: "Delete request" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(await within(dialog).findByRole("button", { name: "Delete request" }));
  expect(await screen.findByText("SR-0001 deleted.")).toBeInTheDocument();
  await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
  expect(screen.queryByRole("link", { name: "Open SR-0001" })).not.toBeInTheDocument();
});

test("DEF-010 a Standard User is not offered delete in the list", async () => {
  const { api } = fakeApi();
  show(api, standard);
  await screen.findByRole("link", { name: "Open SR-0001" });
  expect(screen.queryByRole("button", { name: "Delete SR-0001" })).not.toBeInTheDocument();
});

test("SR-ACTION-01 offers one creation action in the empty state", async () => {
  const { api } = fakeApi({
    list: vi.fn().mockResolvedValue({
      items: [],
      page: 1,
      more: false,
      counts: { open: 0, needsMe: 0, unassigned: 0, overdue: 0 },
    }),
  });
  show(api);
  expect(await screen.findByText("No open requests.")).toBeInTheDocument();
  const action = screen.getByRole("button", { name: "New Request" });
  fireEvent.click(action);
  expect(await screen.findByRole("dialog", { name: "New service request" })).toBeInTheDocument();
});
