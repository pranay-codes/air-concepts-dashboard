import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import type { Profile } from "../api/contracts";
import { ServiceRequestForm } from "./ServiceRequestForm";
import { ServiceRequests } from "./ServiceRequests";
import { detail, director, entityA, entityB, fakeApi, standard } from "./testData";

function show(api: ReturnType<typeof fakeApi>["api"], profile: Profile = director) {
  const onDirty = vi.fn();
  render(
    <ServiceRequests
      api={api}
      profile={profile}
      entity={entityA}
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
  expect(await screen.findByRole("button", { name: "Open SR-0001" })).toBeInTheDocument();
  expect(screen.getByText("Kiwi Cafe")).toBeInTheDocument();
  expect(screen.getByText("Arrange an assessment")).toBeInTheDocument();
  expect(screen.getByText("Jay Example")).toBeInTheDocument();
  expect(serviceRequests.list).toHaveBeenCalledWith(
    { entityId: "a", filter: "OPEN", status: "", search: "", page: 1 },
    expect.anything(),
  );
});

test("SR-FR-21 filters by what needs attention and says when nothing matches", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  await screen.findByRole("button", { name: "Open SR-0001" });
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
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
  fillRequired();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await screen.findByRole("alert");
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalledTimes(2));
  const [first, second] = serviceRequests.save.mock.calls;
  expect(first?.[0]).toBe(second?.[0]);
  expect(first?.[1]).toMatchObject({ entityId: "a", customerName: "Kiwi Cafe", version: -1 });
});

test("SR-FR-01 does not send a request with required fields missing", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  expect(await screen.findByText("Enter the customer name.")).toBeInTheDocument();
  expect(screen.getByLabelText("Customer name")).toHaveAttribute("aria-invalid", "true");
  expect(serviceRequests.save).not.toHaveBeenCalled();
});

test("SR-FR-01 sends the contact name, email, phone and mobile separately", async () => {
  const { api, serviceRequests } = fakeApi();
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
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
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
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
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
  fillRequired();
  expect(await screen.findByText(/SR-0009/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Create request" }));
  await waitFor(() => expect(serviceRequests.save).toHaveBeenCalled());
});

test("closing the form with typed details asks first", async () => {
  const { api } = fakeApi();
  const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
  fill("Customer name", "Kiwi Cafe");
  fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
  expect(confirm).toHaveBeenCalled();
  expect(within(screen.getByRole("dialog")).getByLabelText("Customer name")).toHaveValue(
    "Kiwi Cafe",
  );
});

test("SR-FR-01 a Standard User is not offered request creation", async () => {
  const { api } = fakeApi();
  show(api, standard);
  await screen.findByRole("button", { name: "Open SR-0001" });
  expect(screen.queryByRole("button", { name: "New request" })).not.toBeInTheDocument();
});

test("a failed load offers a retry", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.list.mockRejectedValueOnce(new Error("down"));
  show(api);
  fireEvent.click(await screen.findByRole("button", { name: "Retry requests" }));
  expect(await screen.findByRole("button", { name: "Open SR-0001" })).toBeInTheDocument();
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
  fireEvent.click(await screen.findByRole("button", { name: "New request" }));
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
