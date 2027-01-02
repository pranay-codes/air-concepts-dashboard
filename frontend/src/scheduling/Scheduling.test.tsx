import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import Scheduling from "./Scheduling";
import type { DashboardApi } from "../api/dashboard";
import type { Role } from "../api/contracts";
import { addDays, businessDate, dateLabel, wallInstant } from "./calendarModel";
import type { ScheduleEmployee, ScheduleEntry } from "./contracts";
import { fakeApi } from "../servicerequests/testData";

const today = businessDate();
const ALEX = { id: "me", name: "Alex Example", active: true };
const JAY = { id: "jay", name: "Jay Rivera", active: true };

function visit(overrides: Partial<ScheduleEntry> = {}): ScheduleEntry {
  return {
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
    ...overrides,
  };
}

function workspace(
  entries: ScheduleEntry[] = [],
  employees: ScheduleEmployee[] = [ALEX],
  role: Role = "DIRECTOR",
  readOnly = false,
) {
  const api = {
    scheduleCalendar: vi.fn().mockResolvedValue({ entries, employees, truncated: false }),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
  };
  const view = render(
    <Scheduling
      readOnly={readOnly}
      api={api as unknown as DashboardApi}
      profile={{ subject: "me", role, displayName: "Alex" }}
      entities={[
        { id: "a", displayName: "A" },
        { id: "b", displayName: "B" },
      ]}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  return { api, ...view };
}
it("DEF-087 read-only scheduling hides creation and unscheduled work controls", async () => {
  workspace([visit()], [ALEX], "STANDARD_USER", true);
  await screen.findByRole("region", { name: "Week schedule" });
  expect(screen.queryByRole("button", { name: /new schedule/i })).not.toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /unscheduled work/i })).not.toBeInTheDocument();
});
const chooseView = (name: string) => fireEvent.click(screen.getByRole("button", { name }));

describe("SCHED-CAL-02 calendar views", () => {
  it("AC-01 SCHED-CAL-02 defaults to a local Week on desktop and offers every view", async () => {
    const { api } = workspace([], []);
    expect(await screen.findByText(/No employees are selected/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Week" })).toHaveAttribute("aria-pressed", "true");
    for (const name of ["Day", "Work week", "Month", "Agenda", "Team"])
      expect(screen.getByRole("button", { name })).toBeInTheDocument();
    expect(api.scheduleCalendar).toHaveBeenCalledTimes(1);
  });

  it("switches between Work week and Week without another request and remembers the view", async () => {
    const { api, unmount } = workspace([visit()]);
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Work week");
    expect(await screen.findByRole("region", { name: "Work week schedule" })).toBeInTheDocument();
    expect(api.scheduleCalendar).toHaveBeenCalledTimes(1);
    unmount();
    workspace([visit()]);
    expect(await screen.findByRole("region", { name: "Work week schedule" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Work week" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  });

  it("FR-01 SCHED-CAL-08 shows a shared commitment once combined and in each assignee's Team column", async () => {
    workspace([visit({ employeeIds: ["me", "jay"] })], [ALEX, JAY]);
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Day");
    const day = await screen.findByRole("region", { name: "Day schedule" });
    const card = within(day).getByRole("button", { name: /Quoting · Long visit/ });
    expect(within(day).getAllByRole("button", { name: /Quoting · Long visit/ })).toHaveLength(1);
    // SCHED-CAL-03: both assignees appear by name and initials, not by colour alone.
    expect(card).toHaveAccessibleName(/Alex Example, Jay Rivera/);
    expect(card).toHaveTextContent("AE");
    expect(card).toHaveTextContent("JR");
    chooseView("Team");
    const team = await screen.findByRole("region", { name: "Team schedule by employee" });
    expect(within(team).getAllByRole("button", { name: /Quoting · Long visit/ })).toHaveLength(2);
    expect(
      within(team).getByRole("group", { name: `Jay Rivera, ${dateLabel(today)}` }),
    ).toBeInTheDocument();
  });

  it("SCHED-CAL-11 Agenda groups commitments by date from the selected day", async () => {
    workspace([
      visit(),
      visit({
        id: "later",
        customerName: "Tomorrow client",
        startsAt: wallInstant(`${addDays(today, 1)}T09:00`),
        endsAt: wallInstant(`${addDays(today, 1)}T10:00`),
      }),
    ]);
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Agenda");
    const agenda = await screen.findByRole("region", { name: "Agenda" });
    const headings = within(agenda).getAllByRole("heading", { level: 3 });
    expect(headings[0]).toHaveTextContent(/^Today · /);
    expect(headings[1]).toHaveTextContent(/^Tomorrow · /);
    expect(
      within(agenda).getByRole("button", { name: /Quoting · Tomorrow client/ }),
    ).toBeInTheDocument();
  });
});

describe("SCHED-CAL-03 SCHED-CAL-07 entity colours, job type and sync notes", () => {
  const surface = (name: RegExp) =>
    screen.getByRole("button", { name }).style.getPropertyValue("--ev-surface");

  it("SCHED-CAL-03 colours cards by entity, not by employee, and lists the entities", async () => {
    workspace(
      [
        visit({ id: "one", customerName: "Alex in A" }),
        visit({ id: "two", customerName: "Jay in A", employeeIds: ["jay"] }),
        visit({ id: "three", customerName: "Alex in B", entityId: "b", entityName: "B" }),
      ],
      [ALEX, JAY],
    );
    await screen.findByRole("region", { name: "Week schedule" });
    expect(surface(/Quoting · Alex in A/)).toBe(surface(/Quoting · Jay in A/));
    expect(surface(/Quoting · Alex in A/)).not.toBe(surface(/Quoting · Alex in B/));
    const legend = screen.getByRole("list", { name: "Entity colours" });
    expect(
      within(legend)
        .getAllByRole("listitem")
        .map((item) => item.textContent),
    ).toEqual(["A", "B"]);
  });

  it("SCHED-CAL-07 shows the job type on the card", async () => {
    workspace([
      visit(),
      visit({ id: "fix", kind: "OPERATIONAL", jobType: "MAINTENANCE", customerName: "Fix" }),
      visit({ id: "old", kind: "OPERATIONAL", customerName: "Old work" }),
    ]);
    await screen.findByRole("region", { name: "Week schedule" });
    expect(screen.getByRole("button", { name: /Quoting · Long visit/ })).toHaveTextContent(
      "Quoting appointment · A",
    );
    expect(screen.getByRole("button", { name: /· Fix,/ })).toHaveTextContent("Maintenance · A");
    expect(screen.getByRole("button", { name: /Job · Old work/ })).toHaveTextContent(
      "Operational job · A",
    );
  });

  it("SCHED-CAL-12 omits the vWork synced note and keeps failed and pending", async () => {
    workspace([
      visit({ id: "ok", customerName: "Synced", syncStatus: "SYNCED" }),
      visit({ id: "bad", customerName: "Broken", syncStatus: "FAILED" }),
      visit({ id: "wait", customerName: "Waiting", syncStatus: "PENDING" }),
    ]);
    await screen.findByRole("region", { name: "Week schedule" });
    const synced = screen.getByRole("button", { name: /Quoting · Synced/ });
    expect(synced).not.toHaveTextContent(/vWork/);
    expect(synced).not.toHaveAccessibleName(/vWork/);
    expect(screen.getByRole("button", { name: /Quoting · Broken/ })).toHaveTextContent(
      "vWork failed",
    );
    expect(screen.getByRole("button", { name: /Quoting · Waiting/ })).toHaveTextContent(
      "vWork pending",
    );
  });
});

describe("SCHED-CAL-04 employee and entity filters", () => {
  it("hides deselected employees and offers Select all and Clear all", async () => {
    workspace(
      [visit(), visit({ id: "jay-visit", customerName: "Jay work", employeeIds: ["jay"] })],
      [ALEX, JAY],
    );
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Day");
    await screen.findByRole("button", { name: /Quoting · Jay work/ });
    fireEvent.click(screen.getByRole("button", { name: "Alex Example" }));
    expect(screen.queryByRole("button", { name: /Quoting · Long visit/ })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Quoting · Jay work/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Selected (1)" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    fireEvent.click(screen.getByRole("button", { name: "Clear all" }));
    expect(screen.getByText(/No employees are selected/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Select all" }));
    expect(screen.getByRole("button", { name: /Quoting · Long visit/ })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "My schedule" }));
    expect(screen.queryByRole("button", { name: /Quoting · Jay work/ })).not.toBeInTheDocument();
  });

  it("FR-01 shows other entities' commitments as Busy without their details", async () => {
    workspace([visit({ entityId: "b", entityName: "B", customerName: "Private client" })]);
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Day");
    await screen.findByRole("button", { name: /Quoting · Private client/ });
    fireEvent.change(screen.getByRole("combobox", { name: "Entity" }), { target: { value: "a" } });
    expect(screen.queryByText(/Private client/)).not.toBeInTheDocument();
    expect(screen.getByText(/^Busy · \d/)).toBeInTheDocument();
  });
});

it("FR-01 FR-07 opens an empty slot in a modal while retaining the calendar and entity context", async () => {
  workspace();
  await screen.findByRole("region", { name: "Week schedule" });
  fireEvent.change(screen.getByRole("combobox", { name: "Entity" }), { target: { value: "b" } });
  const slot = screen.getAllByRole("button", { name: /^Add schedule on / })[0]!;
  expect(slot).toBeEmptyDOMElement();
  fireEvent.click(slot);
  const editor = screen.getByRole("dialog", { name: "New schedule" });
  expect(screen.getByRole("region", { name: "Week schedule" })).toBeInTheDocument();
  expect(within(editor).getByLabelText("Entity", { exact: true })).toHaveValue("b");
  expect(within(editor).getByRole("checkbox", { name: "Alex Example" })).toBeChecked();
});

describe("SCHED-CAL-09 commitment preview", () => {
  it("opens a lightweight preview, then the full form, and Escape returns focus to the card", async () => {
    workspace([visit()]);
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Day");
    const card = await screen.findByRole("button", { name: /Quoting · Long visit/ });
    fireEvent.click(card);
    const preview = screen.getByRole("dialog", { name: "Quoting · Long visit" });
    expect(within(preview).getByText("Inspection")).toBeInTheDocument();
    expect(within(preview).getByText(/Alex Example/)).toHaveTextContent("(responsible)");
    fireEvent.keyDown(preview, { key: "Escape" });
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(card).toHaveFocus();
    expect(screen.getByRole("button", { name: "Day" })).toHaveAttribute("aria-pressed", "true");
    fireEvent.click(card);
    fireEvent.click(screen.getByRole("button", { name: "Open details" }));
    expect(screen.getByRole("heading", { name: "Schedule details" })).toBeInTheDocument();
  });

  it("AC-13 SCHED-CAL-12 a Standard User cannot drag another employee's commitment", async () => {
    workspace(
      [
        visit({
          id: "other",
          customerName: "Jay only",
          employeeIds: ["jay"],
          startsAt: wallInstant(`${addDays(today, 1)}T08:00`),
          endsAt: wallInstant(`${addDays(today, 1)}T09:00`),
        }),
        visit({
          id: "mine",
          customerName: "Mine",
          startsAt: wallInstant(`${addDays(today, 1)}T10:00`),
          endsAt: wallInstant(`${addDays(today, 1)}T11:00`),
        }),
      ],
      [ALEX, JAY],
      "STANDARD_USER",
    );
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Week");
    // Tomorrow is in the next displayed week when today is Sunday.
    if (new Date(`${today}T12:00:00Z`).getUTCDay() === 0)
      fireEvent.click(screen.getByRole("button", { name: "Next" }));
    const week = await screen.findByRole("region", { name: "Week schedule" });
    expect(within(week).getByRole("button", { name: /Jay only/ })).toHaveAttribute(
      "draggable",
      "false",
    );
    expect(within(week).getByRole("button", { name: /Quoting · Mine/ })).toHaveAttribute(
      "draggable",
      "true",
    );
    fireEvent.click(within(week).getByRole("button", { name: /Jay only/ }));
    expect(screen.getByText(/View only/)).toBeInTheDocument();
  });

  it("SCHED-CAL-08 lists every hidden overlapping commitment from the overflow control", async () => {
    const many = Array.from({ length: 5 }, (_, i) =>
      visit({
        id: `v${i}`,
        customerName: `Overlap ${i}`,
        startsAt: wallInstant(`${today}T10:00`),
        endsAt: wallInstant(`${today}T11:00`),
      }),
    );
    workspace(many);
    await screen.findByRole("region", { name: "Week schedule" });
    chooseView("Week");
    const more = await screen.findByRole("button", { name: /Show 3 more overlapping commitments/ });
    act(() => more.click());
    const list = screen.getByRole("dialog", { name: "3 overlapping commitments" });
    expect(within(list).getAllByRole("button", { name: /Overlap/ })).toHaveLength(3);
  });
});

it("FR-06 collapses the jobs panel without losing the calendar", async () => {
  workspace();
  await screen.findByRole("heading", { name: "Unscheduled jobs" });
  fireEvent.click(screen.getByRole("button", { name: /Unscheduled work/ }));
  expect(screen.queryByRole("heading", { name: "Unscheduled jobs" })).not.toBeInTheDocument();
  expect(screen.getByRole("region", { name: "Week schedule" })).toBeInTheDocument();
});

it("DEF-001 dropping an unscheduled request opens a linked assessment at the chosen slot", async () => {
  const { api: requestApi } = fakeApi();
  const api = {
    ...requestApi,
    scheduleCalendar: vi
      .fn()
      .mockResolvedValue({ entries: [], employees: [ALEX], truncated: false }),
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
  chooseView("Month");
  await screen.findByRole("region", { name: "Month calendar" });
  const slot = screen.getAllByRole("button", { name: /^Add schedule on / })[0]!;
  fireEvent.drop(slot.parentElement!, {
    dataTransfer: {
      getData: (type: string) =>
        type === "application/x-schedule-request"
          ? JSON.stringify({ id: "r1", entityId: "a" })
          : "",
    },
  });
  expect(await screen.findByText(/For service request SR-/)).toBeInTheDocument();
  expect(screen.getByRole("checkbox", { name: "Alex Example" })).toBeChecked();
});

it("SR-FR-12 opens and closes unscheduled work in a mobile sheet", async () => {
  const original = window.matchMedia;
  window.matchMedia = vi.fn().mockImplementation(() => ({
    matches: true,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  })) as unknown as typeof window.matchMedia;
  try {
    workspace();
    const button = screen.getByRole("button", { name: /Unscheduled work/ });
    expect(button).toHaveAttribute("aria-expanded", "false");
    button.focus();
    fireEvent.click(button);
    const sheet = screen.getByRole("dialog", { name: "Unscheduled work" });
    expect(within(sheet).getByText("Unscheduled service requests")).toBeInTheDocument();
    fireEvent.keyDown(sheet, { key: "Escape" });
    expect(screen.queryByRole("dialog", { name: "Unscheduled work" })).not.toBeInTheDocument();
    expect(button).toHaveFocus();
  } finally {
    window.matchMedia = original;
  }
});

it("SCHED-CAL-03 uses the colour saved for an entity on its cards and key", async () => {
  const api = {
    scheduleCalendar: vi
      .fn()
      .mockResolvedValue({ entries: [visit()], employees: [ALEX], truncated: false }),
    scheduleChoices: vi.fn().mockResolvedValue({ items: [], page: 1, more: false }),
  };
  render(
    <Scheduling
      api={api as unknown as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Alex" }}
      entities={[{ id: "a", displayName: "A", calendarColour: "#123456" }]}
      onDirty={vi.fn()}
      onAccessDenied={vi.fn()}
      onOpenJob={vi.fn()}
    />,
  );
  await screen.findByRole("region", { name: "Week schedule" });
  expect(
    screen
      .getByRole("button", { name: /Quoting · Long visit/ })
      .style.getPropertyValue("--ev-solid"),
  ).toBe("#123456");
  const key = screen.getByRole("list", { name: "Entity colours" });
  expect(within(key).getByRole("listitem").innerHTML).toContain("rgb(18, 52, 86)");
});
