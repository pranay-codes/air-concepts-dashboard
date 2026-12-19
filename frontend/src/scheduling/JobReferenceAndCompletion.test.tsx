import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import Scheduling from "./Scheduling";
import { ScheduleSearch } from "./ScheduleSearch";
import type { DashboardApi } from "../api/dashboard";
import { businessDate, wallInstant } from "./calendarModel";
import type { ScheduleEntry } from "./contracts";

const today = businessDate();

function period(overrides: Partial<ScheduleEntry>): ScheduleEntry {
  return {
    id: "period",
    entityId: "a",
    entityName: "A",
    kind: "OPERATIONAL",
    jobId: "job",
    externalJobId: "53573969",
    jobReference: "QU-0048",
    customerName: "Duct repair",
    description: "Repair",
    contactDetails: "021",
    siteAddress: "Auckland",
    notes: "",
    startsAt: wallInstant(`${today}T08:00`),
    endsAt: wallInstant(`${today}T09:00`),
    employeeIds: ["me"],
    responsibleId: null,
    status: "SCHEDULED",
    quoteItemId: null,
    syncStatus: "SYNCED",
    syncError: null,
    lastSyncedAt: null,
    externalRef: null,
    quoteNumber: null,
    xeroQuoteId: null,
    jobStatus: "ASSIGNED",
    xeroContactId: null,
    xeroContactName: null,
    version: 0,
    ...overrides,
  };
}

async function open(entry: ScheduleEntry) {
  const onOpenJob = vi.fn();
  render(
    <Scheduling
      api={
        {
          scheduleCalendar: vi.fn().mockResolvedValue({
            entries: [entry],
            employees: [{ id: "me", name: "Alex", active: true }],
            truncated: false,
          }),
          scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
        } as unknown as DashboardApi
      }
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Alex" }}
      entities={[{ id: "a", displayName: "A" }]}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={onOpenJob}
    />,
  );
  await screen.findByRole("region", { name: "Week schedule" });
  fireEvent.click(screen.getByRole("button", { name: "Day" }));
  const table = await screen.findByRole("region", { name: "Day schedule" });
  return { table, onOpenJob };
}
/** SCHED-CAL-09: a card opens its preview; Open details opens the schedule form. */
function openDetails(card: HTMLElement) {
  fireEvent.click(card);
  fireEvent.click(screen.getByRole("button", { name: "Open details" }));
}

describe("DEF-008 vWork jobs are named by their third-party ID", () => {
  it("shows the third-party ID on the calendar and in the editor, and still opens by vWork ID", async () => {
    const { table, onOpenJob } = await open(period({}));
    const event = within(table).getByRole("button", { name: /Job · QU-0048 · Duct repair/ });
    expect(event).not.toHaveTextContent("53573969");
    openDetails(event);
    const editor = screen.getByRole("dialog");
    expect(within(editor).queryByText(/53573969/)).not.toBeInTheDocument();
    fireEvent.click(within(editor).getByRole("button", { name: "Open vWork job QU-0048" }));
    expect(onOpenJob).toHaveBeenCalledWith("a", "53573969");
  });

  it("falls back to the vWork job ID when there is no third-party ID", async () => {
    const { table } = await open(period({ jobReference: null }));
    openDetails(within(table).getByRole("button", { name: /Job · 53573969 · Duct repair/ }));
    expect(
      within(screen.getByRole("dialog")).getByRole("button", { name: "Open vWork job 53573969" }),
    ).toBeInTheDocument();
  });

  it("lists unscheduled jobs by the label the API gives, without a number sign", async () => {
    render(
      <ScheduleSearch
        api={
          {
            scheduleChoices: vi.fn().mockResolvedValue({
              items: [
                {
                  id: "job",
                  entityId: "a",
                  label: "QU-0048",
                  customerName: "Duct repair",
                  description: "Repair",
                  schedulingStatus: "Unscheduled",
                },
              ],
              page: 1,
              more: false,
            }),
          } as unknown as DashboardApi
        }
        entityId="a"
        type="JOBS"
        queue
        entities={[{ id: "a", displayName: "A" }]}
        onChoose={vi.fn()}
      />,
    );
    const job = await screen.findByRole("button", { name: /Duct repair/ });
    expect(job).toHaveTextContent("QU-0048 · A");
    expect(job).not.toHaveTextContent("#");
  });
});

describe("DEF-009 a work period whose vWork job is completed", () => {
  it("shows Completed and cannot be edited, cancelled or extended", async () => {
    const { table } = await open(period({ status: "COMPLETED", jobStatus: "COMPLETED" }));
    const event = within(table).getByRole("button", { name: /Job · QU-0048/ });
    expect(event).toHaveTextContent("Completed");
    expect(event).toHaveAttribute("draggable", "false");
    openDetails(event);
    const editor = screen.getByRole("dialog");
    expect(
      within(editor).getByText(/read-only for your role or this terminal record/),
    ).toBeInTheDocument();
    expect(within(editor).queryByRole("button", { name: /^Save/ })).not.toBeInTheDocument();
    expect(
      within(editor).queryByRole("button", { name: /^Cancel (appointment|work period)/ }),
    ).not.toBeInTheDocument();
    expect(
      within(editor).queryByRole("button", { name: "Add another work period" }),
    ).not.toBeInTheDocument();
  });
});
