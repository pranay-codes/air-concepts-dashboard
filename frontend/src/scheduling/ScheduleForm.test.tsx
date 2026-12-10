import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { ScheduleForm } from "./ScheduleForm";
import type { DashboardApi } from "../api/dashboard";
import type { ScheduleEntry } from "./contracts";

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
