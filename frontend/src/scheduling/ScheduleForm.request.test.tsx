import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import type { Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import type { ScheduleEntry } from "./contracts";
import { ScheduleForm, syncMessage, type ScheduleSelection } from "./ScheduleForm";
import { canEdit } from "./calendarModel";

const entry: ScheduleEntry = {
  id: "v1",
  entityId: "a",
  entityName: "A",
  kind: "QUOTING",
  jobId: null,
  externalJobId: null,
  customerName: "Kiwi Cafe",
  contactDetails: "021 000 000",
  siteAddress: "1 Queen Street",
  description: "Heat pump not cooling",
  notes: "",
  startsAt: "2099-12-10T20:00:00Z",
  endsAt: "2099-12-10T21:00:00Z",
  employeeIds: ["me"],
  responsibleId: "me",
  status: "SCHEDULED",
  quoteItemId: null,
  version: 1,
  syncStatus: null,
  syncError: null,
  lastSyncedAt: null,
  externalRef: null,
  quoteNumber: null,
  xeroQuoteId: null,
  jobStatus: null,
  xeroContactId: null,
  xeroContactName: null,
  serviceRequestId: "r1",
  serviceRequestReference: "SR-0001",
};

const director: Profile = { subject: "me", role: "DIRECTOR", displayName: "Me" };
const templates = [
  { id: "101", name: "Install", isDefault: true },
  { id: "202", name: "Repair", isDefault: false },
];

function show(selection: ScheduleSelection, profile: Profile = director, jobTypes = templates) {
  const api = {
    scheduleVworkTemplates: vi.fn().mockResolvedValue(jobTypes),
    scheduleCalendar: vi.fn().mockResolvedValue({ entries: [], employees: [], truncated: false }),
    scheduleAction: vi.fn().mockResolvedValue({}),
    saveSchedule: vi.fn().mockResolvedValue({ saved: true, entry, conflicts: [] }),
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "c1", name: "Bayside Club" }]),
    resolveScheduleContact: vi.fn().mockResolvedValue({
      id: "c1",
      entityId: "a",
      name: "Bayside Club",
      contactDetails: "Jo · 027 111",
      streetAddress: "5 Marine Parade",
      postalAddress: "PO Box 9",
      fetchedAt: "2026-12-12T00:00:00Z",
    }),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
    serviceRequests: {
      list: vi.fn().mockResolvedValue({
        items: [
          {
            id: "r1",
            entityId: "a",
            entityName: "A",
            reference: "SR-0001",
            customerName: "Kiwi Cafe",
            siteAddress: "1 Queen Street",
            issueDescription: "Heat pump not cooling",
          },
        ],
        page: 1,
        more: false,
        counts: {},
      }),
      get: vi.fn().mockResolvedValue({
        summary: {
          id: "r1",
          entityId: "a",
          reference: "SR-0001",
          customerName: "Kiwi Cafe",
          siteAddress: "1 Queen Street",
          issueDescription: "Heat pump not cooling",
        },
        contactDetails: "Sam · 021 000 000",
        preferredDate: "2099-12-24",
        contact: { id: "xc", name: "Kiwi Cafe Ltd", xeroUrl: null },
      }),
    },
  };
  render(
    <ScheduleForm
      api={api as unknown as DashboardApi}
      profile={profile}
      entities={[
        { id: "b", displayName: "B" },
        { id: "a", displayName: "A" },
      ]}
      employees={[{ id: "me", name: "Me", active: true }]}
      selection={selection}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  return api;
}

const details = () => screen.getByRole("region", { name: "Details" });
const existing = { id: entry.id, entry, day: "2099-12-11" };

test("DEF-087 schedule details preserve contact lines and omit routine explanatory text", () => {
  const jobEntry = {
    ...entry,
    kind: "BREAKDOWN" as const,
    jobId: "job-1",
    bookingId: "booking-1",
    contactDetails: "Bruce Wayne\nbruce@example.com\nMobile: 0279982312",
    syncStatus: "SYNCED",
  };
  show({ id: jobEntry.id, entry: jobEntry, day: "2099-12-11" });
  expect(screen.getByText(/bruce@example.com/)).toHaveClass("schedule-contact");
  expect(screen.getByText(/bruce@example.com/).textContent).toContain("\nMobile: 0279982312");
  expect(screen.queryByText(/job type is fixed/i)).not.toBeInTheDocument();
  expect(screen.queryByText(/planned start and duration updated/i)).not.toBeInTheDocument();
});

/** Selects Complete visit and, when its confirmation opens, confirms it. */
function completeVisit() {
  fireEvent.click(screen.getByRole("button", { name: "Complete visit" }));
  const confirm = screen.queryByRole("button", { name: "Confirm completion" });
  if (confirm) fireEvent.click(confirm);
}

test("SR-FR-12 an appointment booked from a request starts filled in and stays linked", async () => {
  const api = show({
    id: "new-visit",
    day: "2099-12-11",
    booking: {
      requestId: "r1",
      reference: "SR-0001",
      entityId: "a",
      customerName: "Kiwi Cafe",
      contactDetails: "021 000 000",
      siteAddress: "1 Queen Street",
      description: "Heat pump not cooling",
      contact: null,
      preferredDate: null,
    },
  });
  expect(screen.getByText(/For service request SR-0001/)).toBeInTheDocument();
  expect(details()).toHaveTextContent("Kiwi Cafe");
  expect(screen.getByLabelText("Entity")).toBeDisabled();
  fireEvent.click(screen.getByRole("button", { name: /^(Save|Create)/ }));
  await waitFor(() => expect(api.saveSchedule).toHaveBeenCalled());
  expect(api.saveSchedule.mock.calls[0]?.[1]).toMatchObject({
    entityId: "a",
    kind: "QUOTING",
    serviceRequestId: "r1",
    siteAddress: "1 Queen Street",
  });
});

test("SR-FR-13 completing a request visit needs an outcome", () => {
  const api = show(existing);
  completeVisit();
  expect(screen.getByRole("alert")).toHaveTextContent("Choose the visit outcome.");
  expect(api.scheduleAction).not.toHaveBeenCalled();
});

test("SR-FR-14 a quote or on-site fix needs findings, then both are sent", async () => {
  const api = show(existing);
  fireEvent.click(screen.getByRole("radio", { name: "Resolved on site" }));
  completeVisit();
  expect(screen.getByRole("alert")).toHaveTextContent("Record what you found");
  expect(api.scheduleAction).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText("What did you find?"), {
    target: { value: "Replaced a fuse" },
  });
  expect(screen.getByRole("checkbox", { name: "This visit is chargeable" })).toBeChecked();
  completeVisit();
  await waitFor(() =>
    expect(api.scheduleAction).toHaveBeenCalledWith("v1", "complete", 1, undefined, {
      outcome: "RESOLVED_ON_SITE",
      findings: "Replaced a fuse",
      chargeable: true,
    }),
  );
});

test("an appointment outside a request completes as before", async () => {
  const unlinked = { ...entry, serviceRequestId: null, serviceRequestReference: null };
  const api = show({ id: "v1", entry: unlinked, day: "2099-12-11" });
  expect(screen.queryByRole("radio", { name: "Resolved on site" })).not.toBeInTheDocument();
  completeVisit();
  await waitFor(() =>
    expect(api.scheduleAction).toHaveBeenCalledWith("v1", "complete", 1, undefined),
  );
});

test("SR-FR-26 the Service Manager may change future entries of their own entity only", () => {
  const manager = { subject: "sm", role: "STANDARD_USER" };
  expect(canEdit(manager, entry, ["a"])).toBe(true);
  expect(canEdit(manager, entry, ["b"])).toBe(false);
  expect(canEdit(manager, entry)).toBe(false);
  expect(canEdit(manager, { ...entry, startsAt: "2020-01-01T00:00:00Z" }, ["a"])).toBe(false);
  expect(canEdit(manager, { ...entry, status: "COMPLETED" }, ["a"])).toBe(false);
});

test("saving the schedule protects an unfinished visit outcome", () => {
  const api = show(existing);
  const confirm = vi.spyOn(window, "confirm").mockReturnValueOnce(false);
  fireEvent.click(screen.getByText("Resolved on site"));
  expect(screen.getByRole("radio", { name: "Resolved on site" })).toBeChecked();
  fireEvent.change(screen.getByLabelText("Notes (optional)"), { target: { value: "Note" } });
  fireEvent.click(screen.getByRole("button", { name: /^(Save|Create)/ }));
  expect(confirm).toHaveBeenCalled();
  expect(api.saveSchedule).not.toHaveBeenCalled();
  confirm.mockRestore();
});

const fresh = { id: "new-visit", day: "2099-12-11", entityId: "a" };
const save = () => fireEvent.click(screen.getByRole("button", { name: /^(Save|Create)/ }));
async function pickRequest() {
  fireEvent.change(screen.getByRole("combobox", { name: "Search service requests" }), {
    target: { value: "Kiwi" },
  });
  fireEvent.click(await screen.findByRole("option", { name: /SR-0001/ }));
  await screen.findByText("SR-0001", { selector: "strong" });
}

test("SR-FR-12 a new appointment is linked to an open service request first", async () => {
  const api = show(fresh);
  await pickRequest();
  expect(api.serviceRequests.list).toHaveBeenCalledWith(
    expect.objectContaining({ entityId: "a", filter: "OPEN" }),
    expect.any(AbortSignal),
  );
  for (const text of [
    "Kiwi Cafe",
    "Sam · 021 000 000",
    "1 Queen Street",
    "Heat pump not cooling",
    "Correct these on the service request.",
  ])
    expect(details()).toHaveTextContent(text);
  for (const label of [
    "Customer name",
    "Contact details",
    "Site address",
    "Appointment description",
  ])
    expect(screen.queryByLabelText(label)).not.toBeInTheDocument();
  // The request holds the contact details, so there is no second contact link to make.
  expect(screen.queryByRole("combobox", { name: /Search Xero contacts/ })).not.toBeInTheDocument();
  save();
  await waitFor(() => expect(api.saveSchedule).toHaveBeenCalled());
  expect(api.saveSchedule.mock.calls[0]?.[1]).toMatchObject({
    kind: "QUOTING",
    serviceRequestId: "r1",
    xeroContactId: "xc",
    customerName: "Kiwi Cafe",
    contactDetails: "Sam · 021 000 000",
    siteAddress: "1 Queen Street",
  });
});

test("SR-FR-12 a request picked in the form moves an unchosen day to its preferred date", async () => {
  show({ ...fresh, dayChosen: false });
  await pickRequest();
  expect(screen.getByLabelText("Date")).toHaveValue("2099-12-24");
});

test("SR-FR-12 a day picked on the calendar or typed is kept over the preferred date", async () => {
  show(fresh);
  await pickRequest();
  expect(screen.getByLabelText("Date")).toHaveValue("2099-12-11");
  cleanup();
  show({ ...fresh, dayChosen: false });
  fireEvent.change(screen.getByLabelText("Date"), { target: { value: "2099-12-15" } });
  await pickRequest();
  expect(screen.getByLabelText("Date")).toHaveValue("2099-12-15");
});

test("SR-FR-12 details missing from the request are named and stop the save", async () => {
  const api = show(fresh);
  const request = await api.serviceRequests.get();
  api.serviceRequests.get.mockResolvedValue({
    ...request,
    contactDetails: "",
    summary: { ...request.summary, siteAddress: "" },
  });
  await pickRequest();
  save();
  expect(
    screen.getByText(
      "Add the contact details, site address to the service request before scheduling.",
    ),
  ).toBeInTheDocument();
  expect(api.saveSchedule).not.toHaveBeenCalled();
});

test("SR-FR-12 removing the request link clears what it filled in", async () => {
  show(fresh);
  await pickRequest();
  fireEvent.click(screen.getByRole("button", { name: "Remove request link" }));
  expect(screen.getByLabelText("Customer name")).toHaveValue("");
  expect(screen.getByLabelText("Customer name")).not.toHaveAttribute("readonly");
  expect(screen.getByLabelText("Contact details")).toHaveValue("");
  expect(screen.getByRole("combobox", { name: "Search service requests" })).toBeInTheDocument();
});

test("SR-FR-12 with no service request the appointment links a contact instead", async () => {
  const api = show(fresh);
  fireEvent.change(screen.getByRole("combobox", { name: "Search Xero contacts" }), {
    target: { value: "Bayside" },
  });
  fireEvent.click(await screen.findByRole("option", { name: "Bayside Club" }));
  await waitFor(() => expect(screen.getByLabelText("Customer name")).toHaveValue("Bayside Club"));
  fireEvent.change(screen.getByLabelText("Appointment description"), {
    target: { value: "Quote a new system" },
  });
  save();
  await waitFor(() => expect(api.saveSchedule).toHaveBeenCalled());
  const body = api.saveSchedule.mock.calls[0]?.[1] as Record<string, unknown>;
  expect(body).toMatchObject({ xeroContactId: "c1", siteAddress: "5 Marine Parade" });
  expect(body).not.toHaveProperty("serviceRequestId");
});

test("SR-FR-12 a new appointment with neither a request nor a contact is not saved", () => {
  const api = show(fresh);
  fireEvent.change(screen.getByLabelText("Customer name"), { target: { value: "Typed by hand" } });
  fireEvent.change(screen.getByLabelText("Contact details"), { target: { value: "021 1" } });
  fireEvent.change(screen.getByLabelText("Site address"), { target: { value: "Somewhere" } });
  fireEvent.change(screen.getByLabelText("Appointment description"), { target: { value: "Look" } });
  save();
  expect(screen.getByText("Link a service request or a contact.")).toBeInTheDocument();
  expect(api.saveSchedule).not.toHaveBeenCalled();
});

test("SR-FR-12 an existing appointment is not asked for a link again", () => {
  const unlinked = { ...entry, serviceRequestId: null, serviceRequestReference: null };
  const api = show({ id: "v1", entry: unlinked, day: "2099-12-11" });
  expect(
    screen.queryByRole("combobox", { name: "Search service requests" }),
  ).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("Notes (optional)"), { target: { value: "Note" } });
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  expect(api.saveSchedule).toHaveBeenCalled();
});

test("SR-FR-12 an operational job does not offer service requests", () => {
  show({ ...fresh, job: { id: "j1", entityId: "a", label: "104" } as never });
  expect(
    screen.queryByRole("combobox", { name: "Search service requests" }),
  ).not.toBeInTheDocument();
});

test("DEF-005 a visit that needs a quote chooses the vWork job type", async () => {
  const api = show(existing);
  expect(screen.queryByLabelText("vWork job type")).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  const select = await screen.findByLabelText("vWork job type");
  expect(api.scheduleVworkTemplates).toHaveBeenCalledWith("a", expect.any(AbortSignal));
  expect(select).toHaveValue("");
  expect(screen.getByRole("option", { name: "Install (default)" })).toBeInTheDocument();
  fireEvent.change(select, { target: { value: "202" } });
  fireEvent.change(screen.getByLabelText("What did you find?"), {
    target: { value: "Outside unit motor isn't working" },
  });
  completeVisit();
  await waitFor(() =>
    expect(api.scheduleAction).toHaveBeenCalledWith("v1", "complete", 1, undefined, {
      outcome: "QUOTE_NEEDED",
      findings: "Outside unit motor isn't working",
      chargeable: false,
      vworkTemplateRef: "202",
    }),
  );
});

test("DEF-005 the selected default job type is sent", async () => {
  const api = show(existing);
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  fireEvent.change(await screen.findByLabelText("vWork job type"), { target: { value: "101" } });
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Leak" } });
  completeVisit();
  await waitFor(() => expect(api.scheduleAction).toHaveBeenCalled());
  expect(api.scheduleAction.mock.calls[0]?.[4]).toMatchObject({ vworkTemplateRef: "101" });
});

test("DEF-005 a standard user must select a template before completing a quote visit", async () => {
  const api = show(existing, { subject: "me", role: "STANDARD_USER", displayName: "Me" });
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  await screen.findByRole("option", { name: "Repair" });
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Leak" } });
  completeVisit();
  expect(
    screen.getByText("Choose a vWork job type before completing the visit."),
  ).toBeInTheDocument();
  expect(api.scheduleAction).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText("vWork job type"), { target: { value: "202" } });
  completeVisit();
  await waitFor(() => expect(api.scheduleAction).toHaveBeenCalled());
  expect(api.scheduleAction.mock.calls[0]?.[4]).toMatchObject({ vworkTemplateRef: "202" });
});

test("DEF-005 template lookup failure is visible and can be retried", async () => {
  const api = show(existing);
  api.scheduleVworkTemplates.mockRejectedValueOnce(new Error("offline"));
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  fireEvent.click(await screen.findByRole("button", { name: "Try again" }));
  expect(await screen.findByRole("option", { name: "Repair" })).toBeInTheDocument();
});

test("DEF-005 a visit can complete with a manual recovery warning when templates cannot load", async () => {
  const api = show(existing);
  api.scheduleVworkTemplates.mockRejectedValueOnce(new Error("offline"));
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  await screen.findByText(/job may need to be created manually/);
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Leak" } });
  completeVisit();
  await waitFor(() => expect(api.scheduleAction).toHaveBeenCalled());
  expect(api.scheduleAction.mock.calls[0]?.[4]?.vworkTemplateRef).toBeUndefined();
});

test("DEF-005 other outcomes, or an entity without templates, send no job type", async () => {
  const api = show(existing, director, []);
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  await waitFor(() => expect(api.scheduleVworkTemplates).toHaveBeenCalled());
  expect(screen.getByLabelText("vWork job type")).toBeDisabled();
  fireEvent.click(screen.getByRole("radio", { name: "Resolved on site" }));
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Fuse" } });
  completeVisit();
  await waitFor(() => expect(api.scheduleAction).toHaveBeenCalled());
  expect(api.scheduleAction.mock.calls[0]?.[4]?.vworkTemplateRef).toBeUndefined();
});

test("DEF-004 a Standard User sees the linked quote number without a Xero link", () => {
  const quoted = { ...entry, status: "QUOTED", quoteNumber: "QU-0040", xeroQuoteId: "q1" };
  const standard: Profile = { subject: "me", role: "STANDARD_USER", displayName: "Me" };
  show({ id: "v1", entry: quoted, day: "2099-12-11" }, standard);
  expect(screen.getByText("Linked quote QU-0040")).toBeInTheDocument();
  expect(screen.queryByRole("link", { name: /Xero quote/ })).not.toBeInTheDocument();
});

test("DEF-004 a Director still gets the Xero quote link", () => {
  const quoted = { ...entry, status: "QUOTED", quoteNumber: "QU-0040", xeroQuoteId: "q1" };
  show({ id: "v1", entry: quoted, day: "2099-12-11" });
  expect(screen.getByRole("link", { name: "Open linked Xero quote QU-0040" })).toHaveAttribute(
    "href",
    "https://go.xero.com/app/quotes/edit/q1",
  );
});

test("DEF-006 the vWork result of a work period is explained", () => {
  expect(syncMessage("SYNCED", null)).toMatch(/planned start and duration updated/);
  expect(syncMessage("FAILED", "VWORK_LATER_PERIOD_NOT_SENT")).toMatch(
    /only the job's first work period/,
  );
  expect(syncMessage("FAILED", "VWORK_UNAVAILABLE")).toMatch(/could not be reached/);
  expect(syncMessage("FAILED", "VWORK_SCHEDULE_REJECTED")).toMatch(/rejected/);
});

test("SCHED-ACT-01 Save changes stays disabled until something changes and never completes the visit", async () => {
  const api = show(existing);
  const save = screen.getByRole("button", { name: "Save changes" });
  expect(save).toBeDisabled();
  expect(screen.queryByRole("button", { name: "Save schedule" })).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("Notes (optional)"), {
    target: { value: "Gate code 12" },
  });
  expect(save).toBeEnabled();
  fireEvent.click(save);
  await waitFor(() => expect(api.saveSchedule).toHaveBeenCalledTimes(1));
  expect(api.scheduleAction).not.toHaveBeenCalled();
});

test("SCHED-ACT-02 Visit status shows the status and Complete visit asks before acting", async () => {
  const api = show(existing);
  const section = screen.getByRole("region", { name: "Visit status" });
  expect(section).toHaveTextContent("Scheduled");
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  fireEvent.change(await screen.findByLabelText("vWork job type"), { target: { value: "202" } });
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Leak" } });
  fireEvent.click(screen.getByRole("button", { name: "Complete visit" }));
  const dialog = screen.getByRole("dialog", { name: "Complete this visit?" });
  expect(dialog).toHaveTextContent("Kiwi Cafe");
  expect(dialog).toHaveTextContent("Awaiting quote");
  expect(dialog).toHaveTextContent("create a draft quote in Xero");
  expect(dialog).toHaveTextContent("will not be sent to the customer");
  expect(api.scheduleAction).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Go back" }));
  expect(screen.queryByRole("dialog", { name: "Complete this visit?" })).not.toBeInTheDocument();
  expect(api.scheduleAction).not.toHaveBeenCalled();
});

test("QUI-05 the confirmation promises no second quote when one is already linked", async () => {
  const api = show(existing);
  const detail = await api.serviceRequests.get();
  api.serviceRequests.get.mockResolvedValue({
    ...detail,
    quotes: [{ removed: false, xeroStatus: "DRAFT" }],
  });
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  fireEvent.change(await screen.findByLabelText("vWork job type"), { target: { value: "202" } });
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Leak" } });
  await screen.findByText(/existing Xero quote will not be replaced/);
  fireEvent.click(screen.getByRole("button", { name: "Complete visit" }));
  const dialog = screen.getByRole("dialog", { name: "Complete this visit?" });
  expect(dialog).toHaveTextContent("The existing Xero quote will not be replaced");
  expect(dialog).not.toHaveTextContent("create a draft quote in Xero");
});

test("SCHED-ACT-03 an on-site fix says no Xero quote is created", () => {
  show(existing);
  fireEvent.click(screen.getByRole("radio", { name: "Resolved on site" }));
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Fuse" } });
  expect(screen.getByRole("checkbox", { name: "This visit is chargeable" })).toBeChecked();
  fireEvent.click(screen.getByRole("button", { name: "Complete visit" }));
  const dialog = screen.getByRole("dialog", { name: "Complete this visit?" });
  expect(dialog).toHaveTextContent("Completed");
  expect(dialog).toHaveTextContent("Yes");
  expect(dialog).toHaveTextContent("one draft invoice is created in Xero");
  expect(dialog).toHaveTextContent("No quote is created in Xero");
});

test("SCHED-ACT-04 confirming twice completes the visit, and creates a quote, once", async () => {
  const api = show(existing);
  api.scheduleAction.mockReturnValue(new Promise(() => {}));
  fireEvent.click(screen.getByRole("radio", { name: "Quote needed" }));
  fireEvent.change(await screen.findByLabelText("vWork job type"), { target: { value: "202" } });
  fireEvent.change(screen.getByLabelText("What did you find?"), { target: { value: "Leak" } });
  fireEvent.click(screen.getByRole("button", { name: "Complete visit" }));
  const confirm = screen.getByRole("button", { name: "Confirm completion" });
  fireEvent.click(confirm);
  fireEvent.click(screen.getByRole("button", { name: /Completing/ }));
  expect(api.scheduleAction).toHaveBeenCalledTimes(1);
});

test("SCHED-ACT-05 unsaved changes must be saved before the visit can be completed", () => {
  const api = show(existing);
  fireEvent.change(screen.getByLabelText("Notes (optional)"), { target: { value: "Edited" } });
  expect(screen.getByRole("button", { name: "Complete visit" })).toBeDisabled();
  expect(screen.getByText("Save your changes before completing this visit.")).toBeInTheDocument();
  expect(api.scheduleAction).not.toHaveBeenCalled();
});

test("SCHED-ACT-06 cancelling is separate, named for the commitment and needs confirmation", async () => {
  const api = show(existing);
  fireEvent.click(screen.getByRole("button", { name: "Cancel appointment" }));
  expect(screen.getByRole("dialog", { name: "Cancel this appointment?" })).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Keep it" }));
  expect(api.scheduleAction).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Cancel appointment" }));
  const dialog = screen.getByRole("dialog", { name: "Cancel this appointment?" });
  fireEvent.click(within(dialog).getByRole("button", { name: "Cancel appointment" }));
  await waitFor(() =>
    expect(api.scheduleAction).toHaveBeenCalledWith("v1", "cancel", 1, undefined),
  );
});
