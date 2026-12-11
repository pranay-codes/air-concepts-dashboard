import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import type { Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import type { ScheduleEntry } from "./contracts";
import { ScheduleForm, type ScheduleSelection } from "./ScheduleForm";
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

function show(selection: ScheduleSelection, profile: Profile = director) {
  const api = {
    scheduleCalendar: vi.fn().mockResolvedValue({ entries: [], employees: [], truncated: false }),
    scheduleAction: vi.fn().mockResolvedValue({}),
    saveSchedule: vi.fn().mockResolvedValue({ saved: true, entry, conflicts: [] }),
    searchScheduleContacts: vi.fn().mockResolvedValue([]),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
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

const existing = { id: entry.id, entry, day: "2099-12-11" };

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
    },
  });
  expect(screen.getByText(/For service request SR-0001/)).toBeInTheDocument();
  expect(screen.getByLabelText("Customer name")).toHaveValue("Kiwi Cafe");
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
  fireEvent.click(screen.getByRole("button", { name: "Mark visit complete" }));
  expect(screen.getByRole("alert")).toHaveTextContent("Choose the visit outcome.");
  expect(api.scheduleAction).not.toHaveBeenCalled();
});

test("SR-FR-14 a quote or on-site fix needs findings, then both are sent", async () => {
  const api = show(existing);
  fireEvent.click(screen.getByRole("radio", { name: "Resolved on site" }));
  fireEvent.click(screen.getByRole("button", { name: "Mark visit complete" }));
  expect(screen.getByRole("alert")).toHaveTextContent("Record what you found");
  expect(api.scheduleAction).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText("What did you find?"), {
    target: { value: "Replaced a fuse" },
  });
  fireEvent.click(screen.getByRole("checkbox", { name: "This visit is chargeable" }));
  fireEvent.click(screen.getByRole("button", { name: "Mark visit complete" }));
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
  fireEvent.click(screen.getByRole("button", { name: "Mark visit complete" }));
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
  fireEvent.click(screen.getByRole("button", { name: /^(Save|Create)/ }));
  expect(confirm).toHaveBeenCalled();
  expect(api.saveSchedule).not.toHaveBeenCalled();
  confirm.mockRestore();
});
