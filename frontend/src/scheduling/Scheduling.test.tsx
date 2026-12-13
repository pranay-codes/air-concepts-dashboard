import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import Scheduling from "./Scheduling";
import type { DashboardApi } from "../api/dashboard";
import { businessDate, wallInstant } from "./calendarModel";
import type { ScheduleEntry } from "./contracts";
import { fakeApi } from "../servicerequests/testData";

function workspace(entries: ScheduleEntry[] = []) {
  const api = {
    scheduleCalendar: vi.fn().mockResolvedValue({
      entries,
      employees: [{ id: "me", name: "Alex", active: true }],
      truncated: false,
    }),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
  };
  render(
    <Scheduling
      api={api as unknown as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Alex" }}
      entities={[
        { id: "a", displayName: "A" },
        { id: "b", displayName: "B" },
      ]}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  return api;
}

describe("unified scheduling", () => {
  it("AC-01 loads a local default Week calendar and offers all views", async () => {
    const api = {
      scheduleCalendar: vi.fn().mockResolvedValue({ entries: [], employees: [], truncated: false }),
    };
    render(
      <Scheduling
        api={api as unknown as DashboardApi}
        profile={{ subject: "me", role: "STANDARD_USER", displayName: "Me" }}
        entities={[{ id: "a", displayName: "A" }]}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
        onOpenJob={vi.fn()}
      />,
    );
    expect(
      await screen.findByText("No employees are available for this view."),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Week" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "Day" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Month" })).toBeInTheDocument();
    expect(api.scheduleCalendar).toHaveBeenCalledTimes(1);
  });
});

it("FR-01 FR-07 opens an empty slot in a modal while retaining the calendar and entity context", async () => {
  workspace();
  await screen.findByRole("table", { name: "Weekly employee commitments" });
  fireEvent.click(screen.getByRole("button", { name: /Filters/ }));
  fireEvent.change(screen.getByLabelText("Entity filter"), { target: { value: "b" } });
  const slot = screen.getAllByRole("button", { name: /Add schedule Alex/ })[0]!;
  expect(slot).toBeEmptyDOMElement();
  fireEvent.click(slot);
  const editor = screen.getByRole("dialog", { name: "New schedule" });
  expect(screen.getByRole("table", { name: "Weekly employee commitments" })).toBeInTheDocument();
  expect(within(editor).getByLabelText("Entity", { exact: true })).toHaveValue("b");
  expect(within(editor).getByRole("checkbox", { name: "Alex" })).toBeChecked();
});

it("FR-01 shows a multi-hour activity once per employee in Day view", async () => {
  const today = businessDate();
  workspace([
    {
      id: "visit",
      entityId: "a",
      entityName: "A",
      kind: "QUOTING",
      jobId: null,
      externalJobId: null,
      customerName: "Long visit",
      description: "Inspection",
      contactDetails: "021",
      siteAddress: "Auckland",
      notes: "",
      startsAt: wallInstant(`${today}T08:00`),
      endsAt: wallInstant(`${today}T12:00`),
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
    },
  ]);
  await screen.findByRole("table", { name: "Weekly employee commitments" });
  fireEvent.click(screen.getByRole("button", { name: "Day" }));
  const timeline = await screen.findByRole("region", { name: "Hourly employee timeline" });
  expect(within(timeline).getAllByRole("button", { name: /Quoting.*Long visit/ })).toHaveLength(1);
});

it("FR-06 collapses the jobs panel without losing the calendar", async () => {
  workspace();
  await screen.findByRole("heading", { name: "Unscheduled jobs" });
  fireEvent.click(screen.getByRole("button", { name: /Jobs panel/ }));
  expect(screen.queryByRole("heading", { name: "Unscheduled jobs" })).not.toBeInTheDocument();
  expect(screen.getByRole("table", { name: "Weekly employee commitments" })).toBeInTheDocument();
});

it("DEF-001 dropping an unscheduled request opens a linked assessment at the chosen slot", async () => {
  const { api: requestApi } = fakeApi();
  const api = {
    ...requestApi,
    scheduleCalendar: vi.fn().mockResolvedValue({
      entries: [],
      employees: [{ id: "me", name: "Alex", active: true }],
      truncated: false,
    }),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
  };
  render(
    <Scheduling
      api={api as unknown as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Alex" }}
      entities={[{ id: "a", displayName: "A" }]}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  await screen.findByRole("button", { name: /Kiwi Cafe/ });
  const slot = screen.getAllByRole("button", { name: /Add schedule Alex/ })[0]!;
  fireEvent.drop(slot.parentElement!, {
    dataTransfer: {
      getData: (type: string) =>
        type === "application/x-schedule-request"
          ? JSON.stringify({ id: "r1", entityId: "a" })
          : "",
    },
  });
  expect(await screen.findByText(/For service request SR-/)).toBeInTheDocument();
  expect(screen.getByRole("checkbox", { name: "Alex" })).toBeChecked();
});
