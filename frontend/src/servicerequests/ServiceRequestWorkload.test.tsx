import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import type { Workload, WorkloadTask } from "./contracts";
import { RequestSettingsSection } from "./RequestSettingsSection";
import { entityA, fakeApi, jay, settings } from "./testData";
import { WorkloadPanel } from "./WorkloadPanel";

const task = (patch: Partial<WorkloadTask>): WorkloadTask => ({
  kind: "REQUEST",
  id: "t1",
  entityId: "a",
  entityName: "Services",
  label: "SR-0001",
  customerName: "Kiwi Cafe",
  action: "ARRANGE_ASSESSMENT",
  ageDays: 2,
  overdue: false,
  requestId: "r1",
  requestReference: "SR-0001",
  externalId: null,
  ...patch,
});

const workload: Workload = {
  generatedAt: "2026-12-11T00:00:00Z",
  byStatus: [{ status: "NEW", count: 1 }],
  open: 1,
  unassigned: 1,
  overdue: 1,
  truncated: false,
  people: [
    {
      person: null,
      requests: 0,
      quotes: 0,
      jobs: 0,
      invoices: 1,
      overdue: 1,
      tasks: [
        task({
          kind: "INVOICE",
          id: "i1",
          label: "INV-7",
          action: "CREATE_INVOICE",
          overdue: true,
          requestId: null,
          requestReference: null,
          externalId: "8001",
        }),
      ],
    },
    {
      person: jay,
      requests: 1,
      quotes: 1,
      jobs: 0,
      invoices: 0,
      overdue: 0,
      tasks: [
        task({}),
        task({
          kind: "QUOTE_FOLLOW_UP",
          id: "q1",
          label: "QU-0023",
          action: "FOLLOW_UP_QUOTE",
          requestId: null,
          requestReference: null,
        }),
      ],
    },
  ],
};

function show(value: unknown = workload) {
  const fake = fakeApi({ workload: vi.fn().mockResolvedValue(value) });
  const open = { onOpenRequest: vi.fn(), onOpenQuote: vi.fn(), onOpenVworkJob: vi.fn() };
  render(
    <WorkloadPanel
      api={fake.api}
      subject="me"
      entityId={null}
      onAccessDenied={vi.fn()}
      {...open}
    />,
  );
  return { ...fake, ...open };
}

test("SR-FR-29 shows how many of each kind every person holds, unassigned first", async () => {
  show();
  const table = await screen.findByRole("table", { name: /Open work by person/ });
  const rows = within(table).getAllByRole("row");
  expect(rows[1]).toHaveTextContent("Unassigned");
  expect(rows[2]).toHaveTextContent("Jay Example");
  expect(
    within(rows[2]!)
      .getAllByRole("cell")
      .map((cell) => cell.textContent),
  ).toEqual(["1", "1", "0", "0", "0"]);
});

test("SR-FR-29 lists a person's tasks and opens each where it lives", async () => {
  const { onOpenRequest, onOpenQuote, onOpenVworkJob } = show();
  fireEvent.click(await screen.findByRole("button", { name: "Show tasks for Jay Example" }));
  fireEvent.click(screen.getByRole("button", { name: /SR-0001 · Kiwi Cafe/ }));
  fireEvent.click(screen.getByRole("button", { name: /QU-0023/ }));
  expect(onOpenRequest).toHaveBeenCalledWith("a", "r1");
  expect(onOpenQuote).toHaveBeenCalledWith("a", "q1");
  fireEvent.click(screen.getByRole("button", { name: "Show tasks for Unassigned" }));
  fireEvent.click(screen.getByRole("button", { name: /INV-7.*Overdue/ }));
  expect(onOpenVworkJob).toHaveBeenCalledWith("a", "8001");
});

test("SR-FR-29 says when there is no open work", async () => {
  show({ ...workload, people: [], byStatus: [], open: 0, unassigned: 0, overdue: 0 });
  expect(await screen.findByText("No open work.")).toBeInTheDocument();
});

test("a failed workload read offers a retry", async () => {
  const fake = fakeApi({
    workload: vi.fn().mockRejectedValueOnce(new Error("down")).mockResolvedValue(workload),
  });
  render(
    <WorkloadPanel
      api={fake.api}
      subject="me"
      entityId="a"
      onAccessDenied={vi.fn()}
      onOpenRequest={vi.fn()}
      onOpenQuote={vi.fn()}
      onOpenVworkJob={vi.fn()}
    />,
  );
  fireEvent.click(await screen.findByRole("button", { name: "Retry workload" }));
  expect(await screen.findByRole("table")).toBeInTheDocument();
});

test("SR-FR-24 SR-FR-28 a Director sets the overdue threshold and Xero short code", async () => {
  const { api, serviceRequests } = fakeApi({
    saveSettings: vi.fn().mockResolvedValue({ ...settings, overdueWorkingDays: 5 }),
  });
  const onDirty = vi.fn();
  render(
    <RequestSettingsSection
      api={api}
      entities={[entityA]}
      onDirty={onDirty}
      onAccessDenied={vi.fn()}
    />,
  );
  const days = await screen.findByLabelText("Overdue after (working days)");
  fireEvent.change(days, { target: { value: "0" } });
  fireEvent.click(screen.getByRole("button", { name: "Save Services" }));
  expect(screen.getByText("Enter a whole number from 1 to 60.")).toBeInTheDocument();
  expect(serviceRequests.saveSettings).not.toHaveBeenCalled();
  fireEvent.change(days, { target: { value: "5" } });
  expect(onDirty).toHaveBeenLastCalledWith(true);
  fireEvent.click(screen.getByRole("button", { name: "Save Services" }));
  await waitFor(() =>
    expect(serviceRequests.saveSettings).toHaveBeenCalledWith({
      entityId: "a",
      overdueWorkingDays: 5,
      xeroShortCode: null,
      quoteExpiryDays: 14,
    }),
  );
  expect(await screen.findByText("Saved.")).toBeInTheDocument();
  expect(onDirty).toHaveBeenLastCalledWith(false);
});
