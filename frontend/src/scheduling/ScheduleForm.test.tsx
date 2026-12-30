import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { ScheduleForm, type ScheduleSelection } from "./ScheduleForm";
import { wallInstant } from "./calendarModel";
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
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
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
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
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
  expect(screen.getByRole("button", { name: "Complete visit" })).toBeDisabled();
  expect(screen.getByLabelText("Notes (optional)")).toHaveValue("Unsaved details");
  expect(api.scheduleAction).not.toHaveBeenCalled();
});

const people = [
  { id: "me", name: "Me", active: true },
  { id: "jay", name: "Jay", active: true },
];
const job = {
  id: "job",
  entityId: "a",
  label: "104",
  customerName: "Operations client",
  description: "Install ventilation",
  schedulingStatus: "Unscheduled",
};
function create(
  api: unknown,
  {
    selection = {},
    knownEntries,
    entities = [{ id: "a", displayName: "A" }],
    onSaved = () => {},
    onPartialSave = () => {},
  }: {
    selection?: Partial<ScheduleSelection>;
    knownEntries?: ScheduleEntry[];
    entities?: { id: string; displayName: string }[];
    onSaved?: () => void;
    onPartialSave?: () => void;
  } = {},
) {
  return render(
    <ScheduleForm
      api={api as DashboardApi}
      profile={{ subject: "me", role: "DIRECTOR", displayName: "Me" }}
      entities={entities}
      employees={people}
      knownEntries={knownEntries}
      selection={{ id: "new-entry", day: "2099-12-10", ...selection }}
      onClose={() => {}}
      onSaved={onSaved}
      onPartialSave={onPartialSave}
      onDirty={() => {}}
      onAccessDenied={() => {}}
      onOpenJob={() => {}}
    />,
  );
}
const save = () => fireEvent.click(screen.getByRole("button", { name: /^Save/ }));
const saved = { saved: true, entry: fixture(), conflicts: [], acknowledgement: null };

it("FR-07 shows the duration and keeps it when the start time moves", () => {
  create({});
  expect(screen.getByLabelText("Start time")).toHaveValue("08:00");
  expect(screen.getByLabelText("End time")).toHaveValue("09:00");
  fireEvent.click(screen.getByRole("button", { name: "2 h" }));
  fireEvent.change(screen.getByLabelText("Start time"), { target: { value: "13:00" } });
  expect(screen.getByLabelText("End time")).toHaveValue("15:00");
  expect(screen.getByText("Duration: 2 h")).toBeInTheDocument();
});

it("FR-07 explains each missing field beside it and does not save", () => {
  const api = { saveSchedule: vi.fn() };
  create(api);
  save();
  expect(screen.getByLabelText("Customer name")).toHaveAttribute("aria-invalid", "true");
  expect(screen.getByLabelText("Customer name")).toHaveFocus();
  expect(screen.getByLabelText("Customer name")).toHaveAccessibleDescription(
    "Enter the customer name.",
  );
  expect(screen.getByText("Enter the site address.")).toBeInTheDocument();
  expect(api.saveSchedule).not.toHaveBeenCalled();
});

it("FR-04 saves each work period once for the same job and worker", async () => {
  const api = { saveSchedule: vi.fn().mockResolvedValue(saved) };
  const onSaved = vi.fn();
  create(api, { selection: { job }, onSaved });
  fireEvent.click(screen.getByRole("button", { name: "Add work period" }));
  const second = screen.getByRole("group", { name: "Work period 2" });
  expect(within(second).getByLabelText("Date")).toHaveValue("2099-12-11");
  save();
  await waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1));
  expect(api.saveSchedule).toHaveBeenCalledTimes(2);
  const [first, next] = api.saveSchedule.mock.calls;
  expect(first![0]).toBe("new-entry");
  expect(next![0]).not.toBe("new-entry");
  for (const [, body] of api.saveSchedule.mock.calls)
    expect(body).toMatchObject({ jobId: "job", employeeIds: ["me"], version: -1 });
});

it("DEF-002 assigns several workers to an operational work period", async () => {
  const api = { saveSchedule: vi.fn().mockResolvedValue(saved) };
  create(api, { selection: { job } });
  fireEvent.click(screen.getByRole("checkbox", { name: "Jay" }));
  save();
  await waitFor(() =>
    expect(api.saveSchedule).toHaveBeenCalledWith(
      "new-entry",
      expect.objectContaining({ employeeIds: ["me", "jay"] }),
    ),
  );
});

it("FR-04 removes an added work period", () => {
  create({}, { selection: { job } });
  fireEvent.click(screen.getByRole("button", { name: "Add work period" }));
  fireEvent.click(screen.getByRole("button", { name: "Remove work period 2" }));
  expect(screen.queryByRole("group", { name: "Work period 2" })).not.toBeInTheDocument();
});

it("FR-02 offers a single period for quoting appointments", () => {
  create({});
  expect(screen.queryByRole("button", { name: "Add work period" })).not.toBeInTheDocument();
});

it("FR-07 a conflict on a later period does not resubmit the saved one", async () => {
  const conflict = {
    saved: false,
    entry: null,
    acknowledgement: "set-2",
    conflicts: [
      {
        entryId: "other",
        employeeId: "me",
        employeeName: "Me",
        activity: "Busy",
        startsAt: "2099-12-10T19:00:00Z",
        endsAt: "2099-12-10T20:00:00Z",
        version: 0,
      },
    ],
  };
  const api = {
    saveSchedule: vi
      .fn()
      .mockResolvedValueOnce(saved)
      .mockResolvedValueOnce(conflict)
      .mockResolvedValueOnce(saved),
  };
  const onPartialSave = vi.fn();
  const onSaved = vi.fn();
  create(api, { selection: { job }, onPartialSave, onSaved });
  fireEvent.click(screen.getByRole("button", { name: "Add work period" }));
  save();
  fireEvent.click(await screen.findByRole("checkbox", { name: /I acknowledge these conflicts/ }));
  expect(onPartialSave).toHaveBeenCalled();
  expect(screen.getByRole("group", { name: "Work period 1" })).toBeDisabled();
  expect(screen.getByRole("checkbox", { name: "Jay" })).toBeDisabled();
  save();
  await waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1));
  expect(api.saveSchedule).toHaveBeenCalledTimes(3);
  expect(api.saveSchedule.mock.calls[2]![0]).toBe(api.saveSchedule.mock.calls[1]![0]);
  expect(api.saveSchedule.mock.calls[2]![1]).toMatchObject({ acknowledgement: "set-2" });
});

it("FR-07 sends one request when Save is activated twice", () => {
  const api = { saveSchedule: vi.fn().mockReturnValue(new Promise(() => {})) };
  create(api, { selection: { job } });
  const button = screen.getByRole("button", { name: "Save schedule" });
  fireEvent.click(button);
  fireEvent.click(button);
  expect(api.saveSchedule).toHaveBeenCalledTimes(1);
});

it("FR-07 shows a worker's overlapping commitment before saving", async () => {
  const api = {
    scheduleCalendar: vi.fn().mockResolvedValue({
      entries: [
        {
          ...fixture(),
          id: "existing",
          customerName: "Earlier booking",
          employeeIds: ["jay"],
          startsAt: wallInstant("2099-12-10T08:30"),
          endsAt: wallInstant("2099-12-10T10:00"),
        },
      ],
      employees: people,
      truncated: false,
    }),
  };
  create(api);
  await waitFor(() =>
    expect(screen.getByRole("checkbox", { name: "Jay" })).toHaveAccessibleDescription(
      /Overlaps.*Earlier booking/,
    ),
  );
  expect(screen.getByRole("checkbox", { name: "Me" })).toHaveAccessibleDescription(
    "No overlap recorded",
  );
  expect(api.scheduleCalendar).toHaveBeenCalledWith(
    "2099-12-10",
    "2099-12-11",
    expect.any(AbortSignal),
  );
});

it("FR-04 defaults to the worker already used by the job", () => {
  create(
    {},
    {
      selection: { job },
      knownEntries: [{ ...fixture(), kind: "OPERATIONAL", jobId: "job", employeeIds: ["jay"] }],
    },
  );
  expect(screen.getByRole("checkbox", { name: "Jay" })).toBeChecked();
});

it("FR-05 keeps quoting assignments when the activity type is switched and back", () => {
  create({});
  fireEvent.click(screen.getByRole("checkbox", { name: "Jay" }));
  fireEvent.click(screen.getByRole("radio", { name: "Supply and installation" }));
  fireEvent.click(screen.getByRole("radio", { name: "Quoting appointment" }));
  expect(screen.getByRole("checkbox", { name: "Me" })).toBeChecked();
  expect(screen.getByRole("checkbox", { name: "Jay" })).toBeChecked();
  expect(screen.getByLabelText("Responsible employee")).toBeInTheDocument();
});

it("FR-08 changing entity clears the chosen job", () => {
  create(
    {},
    {
      selection: { job },
      entities: [
        { id: "a", displayName: "A" },
        { id: "b", displayName: "B" },
      ],
    },
  );
  expect(screen.getByText("Install ventilation")).toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("Entity"), { target: { value: "b" } });
  expect(screen.queryByText("Install ventilation")).not.toBeInTheDocument();
  expect(screen.getByRole("combobox", { name: "vWork job" })).toBeInTheDocument();
});
