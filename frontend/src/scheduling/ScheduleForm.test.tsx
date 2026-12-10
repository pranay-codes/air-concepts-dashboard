import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { ScheduleForm } from "./ScheduleForm";
import type { DashboardApi } from "../api/dashboard";
import type { ScheduleEntry } from "./contracts";

const fixture = (): ScheduleEntry => ({
  id: "appointment",
  entityId: "a",
  entityName: "A",
  kind: "QUOTING",
  jobId: null,
  externalJobId: null,
  customerName: "Customer",
  contactDetails: "021",
  siteAddress: "Auckland",
  description: "Visit",
  notes: "",
  startsAt: "2099-12-09T19:00:30Z",
  endsAt: "2099-12-09T20:00:45Z",
  employeeIds: ["me"],
  responsibleId: "me",
  status: "SCHEDULED",
  quoteItemId: null,
  syncStatus: null,
  syncError: null,
  lastSyncedAt: null,
  externalRef: null,
  quoteNumber: null,
  xeroQuoteId: null,
  jobStatus: null,
  xeroContactId: null,
  xeroContactName: null,
  version: 0,
});
function form(api: unknown, entry: ScheduleEntry) {
  return (
    <ScheduleForm
      api={api as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Me" }}
      entities={[{ id: "a", displayName: "A" }]}
      employees={[{ id: "me", name: "Me", active: true }]}
      selection={{ id: entry.id, entry, day: "2099-12-10" }}
      onClose={() => {}}
      onSaved={() => {}}
      onDirty={() => {}}
      onAccessDenied={() => {}}
      onOpenJob={() => {}}
    />
  );
}

it("AC-22 preserves exact existing instants when only notes are edited", async () => {
  const entry = fixture();
  const api = {
    saveSchedule: vi
      .fn()
      .mockResolvedValue({ saved: true, entry, conflicts: [], acknowledgement: null }),
  };
  render(form(api, entry));
  fireEvent.change(screen.getByLabelText("Notes (optional)"), {
    target: { value: "Updated note" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save schedule" }));
  await waitFor(() =>
    expect(api.saveSchedule).toHaveBeenCalledWith(
      entry.id,
      expect.objectContaining({
        startsAt: entry.startsAt,
        endsAt: entry.endsAt,
        notes: "Updated note",
      }),
    ),
  );
});

it("FR-04 displays the existing operational customer's description and status", () => {
  const entry = {
    ...fixture(),
    kind: "OPERATIONAL",
    jobId: "job",
    externalJobId: "104",
    responsibleId: null,
    jobStatus: "STARTED",
    description: "Install ventilation",
  };
  render(form({}, entry));
  expect(screen.getByText("Install ventilation")).toBeInTheDocument();
  expect(screen.getByText("Customer", { selector: "dd" })).toBeInTheDocument();
  expect(screen.getByText(/Operational job status: Started/)).toBeInTheDocument();
});
it("AC-22 retains the second autumn occurrence and its sub-minute precision", async () => {
  const entry = {
    ...fixture(),
    startsAt: "2026-04-04T14:30:20.123Z",
    endsAt: "2026-04-04T14:45:40.456Z",
  };
  const api = {
    saveSchedule: vi
      .fn()
      .mockResolvedValue({ saved: true, entry, conflicts: [], acknowledgement: null }),
  };
  render(form(api, entry));
  expect(screen.getByLabelText("Start daylight-saving offset")).toHaveValue("1");
  fireEvent.change(screen.getByLabelText("Notes (optional)"), {
    target: { value: "History note" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save schedule" }));
  await waitFor(() =>
    expect(api.saveSchedule).toHaveBeenCalledWith(
      entry.id,
      expect.objectContaining({ startsAt: entry.startsAt, endsAt: entry.endsAt }),
    ),
  );
});

it("AC-03 workflow actions preserve unsaved scheduling edits", () => {
  const api = { scheduleAction: vi.fn() };
  const entry = {
    id: "appointment",
    entityId: "a",
    entityName: "A",
    kind: "QUOTING",
    jobId: null,
    externalJobId: null,
    customerName: "Customer",
    contactDetails: "021",
    siteAddress: "Auckland",
    description: "Visit",
    notes: "",
    startsAt: "2099-12-09T19:00:00Z",
    endsAt: "2099-12-09T20:00:00Z",
    employeeIds: ["me"],
    responsibleId: "me",
    status: "SCHEDULED",
    quoteItemId: null,
    syncStatus: null,
    syncError: null,
    lastSyncedAt: null,
    externalRef: null,
    quoteNumber: null,
    xeroQuoteId: null,
    jobStatus: null,
    xeroContactId: null,
    xeroContactName: null,
    version: 0,
  } satisfies ScheduleEntry;
  render(
    <ScheduleForm
      api={api as unknown as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Me" }}
      entities={[{ id: "a", displayName: "A" }]}
      employees={[{ id: "me", name: "Me", active: true }]}
      selection={{ id: entry.id, entry, day: "2099-12-10" }}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  fireEvent.change(screen.getByLabelText("Notes (optional)"), {
    target: { value: "Unsaved details" },
  });
  expect(screen.getByRole("button", { name: "Mark visit complete" })).toBeDisabled();
  expect(screen.getByLabelText("Notes (optional)")).toHaveValue("Unsaved details");
  expect(api.scheduleAction).not.toHaveBeenCalled();
});
