import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { DashboardApi } from "../api/dashboard";
import { entryTitle } from "./calendar/EventCard";
import type { ScheduleEntry } from "./contracts";
import { activityLabel, bookingProblem, canAddPeriod, matchesActivity } from "./jobTypes";
import { ScheduleForm, type ScheduleSelection } from "./ScheduleForm";

const booked: ScheduleEntry = {
  id: "day-1",
  entityId: "a",
  entityName: "A",
  kind: "OPERATIONAL",
  jobType: "BREAKDOWN",
  bookingId: "day-1",
  bookingStatus: "FAILED",
  jobId: null,
  externalJobId: null,
  customerName: "Kiwi Cafe",
  contactDetails: "021 000 000",
  siteAddress: "1 Queen Street",
  description: "No cooling",
  notes: "",
  startsAt: "2099-12-10T20:00:00Z",
  endsAt: "2099-12-10T21:00:00Z",
  employeeIds: ["me"],
  responsibleId: null,
  status: "SCHEDULED",
  quoteItemId: null,
  version: 1,
  syncStatus: "FAILED",
  syncError: "VWORK_TEMPLATE_REQUIRED",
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
const created: ScheduleEntry = {
  ...booked,
  jobId: "job-1",
  externalJobId: "77",
  bookingStatus: "SUCCEEDED",
  syncStatus: "SYNCED",
  syncError: null,
  jobStatus: "ASSIGNED",
};
const booking = {
  requestId: "r1",
  reference: "SR-0001",
  entityId: "a",
  customerName: "Kiwi Cafe",
  contactDetails: "021 000 000",
  siteAddress: "1 Queen Street",
  description: "No cooling",
  contact: { id: "xc", name: "Kiwi Cafe Ltd" },
  preferredDate: null,
};

function show(selection: ScheduleSelection, result: ScheduleEntry = created) {
  const api = {
    scheduleCalendar: vi.fn().mockResolvedValue({ entries: [], employees: [], truncated: false }),
    saveSchedule: vi.fn().mockResolvedValue({ saved: true, entry: result, conflicts: [] }),
    createScheduledVworkJob: vi.fn().mockResolvedValue(result),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
    searchScheduleContacts: vi.fn().mockResolvedValue([]),
    serviceRequests: { list: vi.fn().mockResolvedValue({ items: [], more: false, counts: {} }) },
  };
  const onSaved = vi.fn();
  const onAddPeriod = vi.fn();
  render(
    <ScheduleForm
      api={api as unknown as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Me" }}
      entities={[{ id: "a", displayName: "A" }]}
      employees={[{ id: "me", name: "Me", active: true }]}
      selection={selection}
      onClose={vi.fn()}
      onSaved={onSaved}
      onAddPeriod={onAddPeriod}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  return { api, onSaved, onAddPeriod };
}
const fresh = { id: "day-1", day: "2099-12-11", booking };
const choose = (name: string) => fireEvent.click(screen.getByRole("radio", { name }));

describe("FR-01 booking breakdown and maintenance work", () => {
  it("books a breakdown from its request without a quote or a vWork job", async () => {
    const { api, onSaved } = show(fresh);
    choose("Breakdown");
    expect(screen.queryByRole("combobox", { name: "vWork job" })).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Customer name")).not.toBeInTheDocument();
    expect(screen.getByText("No cooling")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Save schedule" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(api.saveSchedule).toHaveBeenCalledWith(
      "day-1",
      expect.objectContaining({
        kind: "OPERATIONAL",
        jobType: "BREAKDOWN",
        jobId: null,
        responsibleId: null,
        serviceRequestId: "r1",
      }),
    );
    expect(api.saveSchedule.mock.calls[0]![1]).not.toHaveProperty("bookingId");
    expect(onSaved).toHaveBeenCalledWith("Booking saved. Its vWork job has been created.");
  });

  it("FR-01 every request-linked activity shows the same fixed details", () => {
    show(fresh);
    for (const type of ["Quoting appointment", "Breakdown", "Maintenance"]) {
      choose(type);
      const details = screen.getByRole("region", { name: "Details" });
      expect(details).toHaveTextContent("1 Queen Street");
      expect(details).toHaveTextContent("No cooling");
      expect(details).toHaveTextContent("Correct these on the service request.");
      for (const label of ["Appointment description", "Contact details", "Site address"])
        expect(screen.queryByLabelText(label)).not.toBeInTheDocument();
    }
  });

  it("FR-01 a job name already used in vWork is explained", () => {
    expect(bookingProblem({ ...booked, syncError: "VWORK_REFERENCE_IN_USE" })).toMatch(
      /already uses this service request's number/,
    );
  });

  it("puts every day of a booking on the first day's vWork job", async () => {
    const { api, onSaved } = show(fresh);
    choose("Maintenance");
    fireEvent.click(screen.getByRole("button", { name: /Add (another )?work period/i }));
    fireEvent.click(screen.getByRole("button", { name: "Save 2 work periods" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(api.saveSchedule).toHaveBeenCalledTimes(2);
    expect(api.saveSchedule.mock.calls[1]![1]).toMatchObject({
      jobType: "MAINTENANCE",
      bookingId: "day-1",
      serviceRequestId: "r1",
    });
  });

  it("needs a service request, and offers supply and installation only outside one", () => {
    const { api } = show({ id: "day-1", day: "2099-12-11" });
    expect(screen.getByRole("radio", { name: "Supply and installation" })).toBeInTheDocument();
    choose("Breakdown");
    fireEvent.click(screen.getByRole("button", { name: "Save schedule" }));
    expect(screen.getByText("Choose the service request for this work.")).toBeInTheDocument();
    expect(api.saveSchedule).not.toHaveBeenCalled();
  });

  it("does not offer supply and installation from a request, which needs an accepted quote", () => {
    show(fresh);
    expect(screen.queryByRole("radio", { name: "Supply and installation" })).toBeNull();
  });

  it("keeps the booking and says why when its vWork job was not created", async () => {
    const { onSaved } = show(fresh, booked);
    choose("Breakdown");
    fireEvent.click(screen.getByRole("button", { name: "Save schedule" }));
    await waitFor(() =>
      expect(onSaved).toHaveBeenCalledWith(
        expect.stringMatching(/^Booking saved\. No vWork template is chosen for breakdown work/),
      ),
    );
  });

  it("FR-01 shows the job site without a second contact form", () => {
    show({
      id: "new",
      day: "2099-12-11",
      job: {
        id: "job-1",
        entityId: "a",
        label: "77",
        customerName: "Kiwi Cafe",
        description: "No cooling",
        schedulingStatus: "Unscheduled",
        siteAddress: "4 Site Road",
        contactDetails: "Alex 021 000 000",
      },
    });
    expect(screen.getByText("4 Site Road")).toBeInTheDocument();
    expect(screen.getByText("Alex 021 000 000")).toBeInTheDocument();
    expect(screen.queryByText("Contact and site details (optional)")).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/Search Xero contacts/)).not.toBeInTheDocument();
  });

  it("FR-01 keeps the request when correcting a failed booking", async () => {
    const { api } = show({ id: "day-1", entry: booked, day: "2099-12-11" });
    fireEvent.click(screen.getByRole("radio", { name: "Maintenance" }));
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    await waitFor(() => expect(api.saveSchedule).toHaveBeenCalled());
    expect(api.saveSchedule.mock.calls[0]![1]).toMatchObject({
      serviceRequestId: "r1",
      bookingId: "day-1",
      jobType: "MAINTENANCE",
      jobId: null,
    });
  });

  it("retries the vWork job from the saved booking", async () => {
    const { api, onSaved } = show({ id: "day-1", entry: booked, day: "2099-12-11" });
    expect(screen.getByText(/No vWork template is chosen/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Complete visit" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Create vWork job" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalledWith("vWork job created."));
    expect(api.createScheduledVworkJob).toHaveBeenCalledExactlyOnceWith("day-1");
  });

  it("fixes the type once the vWork job exists and points to vWork for other changes", () => {
    show({ id: "day-1", entry: created, day: "2099-12-11" });
    expect(screen.queryByRole("radio", { name: "Maintenance" })).not.toBeInTheDocument();
    expect(screen.getByText(/Make address changes and cancellations in vWork/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Create vWork job" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Add another work period" })).toBeInTheDocument();
  });

  it("adds another day to the same booking", async () => {
    const { api, onSaved } = show({
      id: "day-2",
      day: "2099-12-12",
      entityId: "a",
      from: created,
      job: {
        id: "job-1",
        entityId: "a",
        label: "77",
        customerName: "Kiwi Cafe",
        description: "No cooling",
        schedulingStatus: "Scheduled",
      },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save schedule" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(api.saveSchedule.mock.calls[0]![1]).not.toHaveProperty("serviceRequestId");
    expect(api.saveSchedule).toHaveBeenCalledWith(
      "day-2",
      expect.objectContaining({ jobId: "job-1", jobType: "BREAKDOWN", bookingId: "day-1" }),
    );
  });
});

describe("FR-01 job type labels", () => {
  it("names every type, and does not guess one for older job entries", () => {
    const label = (kind: string, jobType: string | null) => activityLabel({ kind, jobType });
    expect(label("QUOTING", null)).toBe("Quoting appointment");
    expect(label("OPERATIONAL", "BREAKDOWN")).toBe("Breakdown");
    expect(label("OPERATIONAL", "MAINTENANCE")).toBe("Maintenance");
    expect(label("OPERATIONAL", "SUPPLY_INSTALLATION")).toBe("Supply and installation");
    expect(label("OPERATIONAL", null)).toBe("Operational job");
  });
  it("titles a booking by its type, before and after its job exists", () => {
    expect(entryTitle(booked)).toBe("Breakdown · Kiwi Cafe");
    expect(entryTitle(created)).toBe("Breakdown · 77 · Kiwi Cafe");
    expect(entryTitle({ ...created, jobType: null })).toBe("Job · 77 · Kiwi Cafe");
  });
  it("filters by type, and by all jobs", () => {
    expect(matchesActivity(booked, "BREAKDOWN")).toBe(true);
    expect(matchesActivity(booked, "OPERATIONAL")).toBe(true);
    expect(matchesActivity(booked, "MAINTENANCE")).toBe(false);
    expect(matchesActivity(booked, "")).toBe(true);
  });
  it("offers another day until the work is finished or cancelled", () => {
    expect(canAddPeriod(booked)).toBe(true);
    expect(canAddPeriod(created)).toBe(true);
    expect(canAddPeriod({ ...created, jobStatus: "COMPLETED" })).toBe(false);
    expect(canAddPeriod({ ...booked, status: "CANCELLED" })).toBe(false);
  });
  it("has no problem to report once the job exists", () => {
    expect(bookingProblem(created)).toBeNull();
    expect(bookingProblem({ ...booked, syncError: "SOMETHING_NEW" })).toMatch(/Try again/);
  });
});
