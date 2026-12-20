import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import type { DashboardApi } from "../api/dashboard";
import { RequestNavigationContext } from "../servicerequests/navigation";
import { summary } from "../servicerequests/testData";
import { profile } from "../test/fixtures";
import { MyWork } from "./MyWork";

const entities = [
  { id: "a", displayName: "Services" },
  { id: "b", displayName: "Commercial" },
];
const entry = (id: string, entityId: string, customerName: string, kind = "QUOTING") => ({
  id,
  entityId,
  entityName: entityId.toUpperCase(),
  kind,
  customerName,
  startsAt: "2026-12-13T08:00:00Z",
  endsAt: "2026-12-13T09:00:00Z",
  status: "SCHEDULED",
});
const task = (entryId: string, entityId: string, customerName: string, patch: object = {}) => ({
  entryId,
  entityId,
  entityName: entityId.toUpperCase(),
  customerName,
  startsAt: "2026-12-01T00:00:00Z",
  ...patch,
});
const empty = {
  needsAction: [],
  waiting: [],
  needsAttention: [],
  vworkJobs: [],
  generatedAt: "2026-12-20T00:00:00Z",
  truncated: false,
};

function fakeApi(patch: Record<string, unknown> = {}) {
  const api = {
    myWork: vi.fn().mockResolvedValue(empty),
    assignedSchedule: vi.fn().mockResolvedValue([]),
    preparationTasks: vi.fn().mockResolvedValue([]),
    serviceRequests: {
      myWork: vi.fn().mockResolvedValue({ items: [], links: [], truncated: false }),
    },
    ...patch,
  };
  return api;
}

function view(
  api: ReturnType<typeof fakeApi>,
  {
    allowed = entities,
    schedule = vi.fn() as ((entity: string, id: string) => void) | null,
    openRequest = vi.fn(),
  } = {},
) {
  return (
    <RequestNavigationContext.Provider value={{ openRequest, openQuote: vi.fn() }}>
      <MyWork
        api={api as unknown as DashboardApi}
        entity={null}
        entities={allowed as never}
        profile={profile}
        onDirty={vi.fn()}
        onAccessDenied={vi.fn()}
        onSelectEntity={vi.fn()}
        onOpenVworkJob={vi.fn()}
        onOpenSchedule={schedule ?? undefined}
        showSync={false}
      />
    </RequestNavigationContext.Provider>
  );
}

it("SR-FR-20 lists a request waiting on the user and opens it", async () => {
  const openRequest = vi.fn();
  const api = fakeApi({
    serviceRequests: {
      myWork: vi.fn().mockResolvedValue({ items: [summary], links: [], truncated: true }),
    },
  });
  render(view(api, { openRequest }));
  const section = await screen.findByRole("region", { name: /^Service requests 1/ });
  expect(within(section).getByText("Arrange an assessment")).toBeInTheDocument();
  expect(section).toHaveTextContent("Open Requests to see the rest.");
  fireEvent.click(within(section).getByRole("link", { name: /Open request SR-0001/ }));
  expect(openRequest).toHaveBeenCalledWith("a", "r1");
});

it("SR-FR-12 lists assigned appointments and opens one", async () => {
  const schedule = vi.fn();
  const api = fakeApi({
    assignedSchedule: vi
      .fn()
      .mockResolvedValue([
        entry("one", "a", "Bayside Club"),
        entry("two", "a", "Dock", "OPERATIONAL"),
      ]),
  });
  render(view(api, { schedule }));
  fireEvent.click(await screen.findByRole("link", { name: "Open visit · Bayside Club" }));
  expect(schedule).toHaveBeenCalledWith("a", "one");
  expect(screen.getByRole("link", { name: "Open work period · Dock" })).toBeInTheDocument();
});

it("AC-02 purges work when an entity is no longer authorised", async () => {
  const api = fakeApi({
    assignedSchedule: vi
      .fn()
      .mockResolvedValue([
        entry("one", "a", "Allowed client"),
        entry("two", "b", "Revoked client"),
      ]),
    preparationTasks: vi.fn().mockResolvedValue([task("three", "b", "Revoked quote")]),
  });
  const { rerender } = render(view(api));
  expect((await screen.findAllByText("Revoked client")).length).toBeGreaterThan(0);
  rerender(view(api, { allowed: [entities[0]!] }));
  await waitFor(() => expect(screen.getByText("Allowed client")).toBeInTheDocument());
  expect(screen.queryByText("Revoked client")).not.toBeInTheDocument();
  expect(screen.queryByText("Revoked quote")).not.toBeInTheDocument();
});

it("does not read scheduling work without the scheduling destination", async () => {
  const api = fakeApi();
  render(view(api, { schedule: null }));
  expect(await screen.findByText(/No open work/)).toBeInTheDocument();
  expect(api.assignedSchedule).not.toHaveBeenCalled();
  expect(api.preparationTasks).not.toHaveBeenCalled();
  expect(screen.queryByRole("button", { name: /Today's appointments/ })).not.toBeInTheDocument();
});

it("DEF-003 shows an uncertain Xero outcome against the affected item and filters to it", async () => {
  const api = fakeApi({
    assignedSchedule: vi.fn().mockResolvedValue([entry("one", "a", "Bayside Club")]),
    preparationTasks: vi
      .fn()
      .mockResolvedValue([task("p", "a", "John Smith", { draftQuoteStatus: "UNKNOWN" })]),
  });
  render(view(api));
  const row = (await screen.findByText("John Smith")).closest("tr")!;
  expect(row).toHaveTextContent(/did not confirm.*Check Xero/);
  expect(row).toHaveTextContent("Blocked");
  fireEvent.click(screen.getByRole("button", { name: "Blocked 1" }));
  expect(screen.queryByText("Bayside Club")).not.toBeInTheDocument();
  expect(screen.getByText("John Smith")).toBeInTheDocument();
});

it("keeps other work visible when one source fails, and does not claim there is none", async () => {
  const api = fakeApi({
    assignedSchedule: vi.fn().mockRejectedValue(new Error("offline")),
  });
  render(view(api));
  expect(
    await screen.findByRole("button", { name: "Retry scheduled appointments" }),
  ).toBeInTheDocument();
  expect(screen.getByText(/counts are incomplete/)).toBeInTheDocument();
  expect(screen.queryByText(/No open work/)).not.toBeInTheDocument();
});

const quote = {
  id: "q1",
  entityId: "a",
  entityName: "Services",
  quoteNumber: "QU-1",
  customerName: "Quote Co",
  nextAction: "FOLLOW_UP",
  stage: "QUOTED",
  attention: [],
  flags: [],
  late: false,
  daysInStage: 1,
  stageEnteredAt: "2026-12-19T00:00:00Z",
};
const job = {
  id: "8001",
  entityId: "a",
  entityName: "Services",
  customerName: "Invoice Co",
  vworkStatus: "COMPLETED",
  nextAction: "READY_TO_INVOICE",
};
const headings = () =>
  screen
    .getAllByRole("heading", { level: 2 })
    .map((h) => (h.textContent ?? "").replace(/\s*\d+$/, ""));
const hierarchy = [
  "Service requests",
  "Scheduled visits and assessments",
  "Quotes to prepare",
  "Quote follow-up and jobs",
  "Invoicing",
];
function hierarchyApi() {
  return fakeApi({
    myWork: vi.fn().mockResolvedValue({ ...empty, needsAction: [quote], vworkJobs: [job] }),
    // The visit ended long ago, so appointments are the most urgent section.
    assignedSchedule: vi.fn().mockResolvedValue([entry("one", "a", "Bayside Club")]),
    preparationTasks: vi.fn().mockResolvedValue([task("p", "a", "John Smith")]),
    serviceRequests: {
      myWork: vi.fn().mockResolvedValue({
        items: [{ ...summary, nextAction: "SCHEDULE_JOB", flags: [] }],
        links: [
          {
            type: "JOB",
            recordId: "u",
            externalId: "8001",
            requestId: "r1",
            reference: "SR-0001",
            customerName: null,
            canLink: false,
          },
        ],
        truncated: false,
      }),
    },
  });
}

it("UI-003 lists sections in service request workflow order, whatever is most urgent", async () => {
  render(view(hierarchyApi()));
  await screen.findByText("Bayside Club");
  await screen.findByText("Invoice Co");
  expect(headings()).toEqual(hierarchy);
});

it("UI-003 keeps the section order when a workload tile filters the work", async () => {
  render(view(hierarchyApi()));
  await screen.findByText("Bayside Club");
  fireEvent.click(screen.getByRole("button", { name: /^Overdue/ }));
  const shown = headings();
  expect(shown).toEqual(hierarchy.filter((title) => shown.includes(title)));
  expect(shown).not.toContain("Service requests");
  fireEvent.click(screen.getByRole("button", { name: /^Needs action/ }));
  expect(headings()[0]).toBe("Service requests");
});

it("UI-003 shows the request reference on supporting work", async () => {
  render(view(hierarchyApi()));
  const invoicing = (await screen.findAllByRole("region", { name: /^Invoicing \d/ }))[0]!;
  expect(
    await within(invoicing).findByRole("link", { name: "Open service request SR-0001" }),
  ).toBeInTheDocument();
});
