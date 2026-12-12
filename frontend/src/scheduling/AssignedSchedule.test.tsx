import { render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { AssignedSchedule } from "./AssignedSchedule";
import type { DashboardApi } from "../api/dashboard";

const entry = (id: string, entityId: string, customerName: string, kind = "QUOTING") => ({
  id,
  entityId,
  entityName: entityId.toUpperCase(),
  kind,
  customerName,
  description: "Visit",
  startsAt: "2026-12-13T08:00:00Z",
  endsAt: "2026-12-13T09:00:00Z",
  status: "SCHEDULED",
  employeeIds: ["me"],
  version: 1,
  serviceRequestReference: kind === "QUOTING" ? "SR-0002" : null,
});

function view(api: unknown, allowed: string[], onOpen = vi.fn()) {
  return (
    <AssignedSchedule
      api={api as DashboardApi}
      subject="me"
      entityId={null}
      allowedEntities={allowed}
      onAccessDenied={vi.fn()}
      onOpen={onOpen}
    />
  );
}

it("SR-FR-12 lists open appointments assigned to the user and opens one", async () => {
  const api = {
    assignedSchedule: vi
      .fn()
      .mockResolvedValue([
        entry("one", "a", "Bayside Club"),
        entry("two", "a", "Dock", "OPERATIONAL"),
      ]),
  };
  const onOpen = vi.fn();
  render(view(api, ["a"], onOpen));
  const button = await screen.findByRole("button", { name: /Quoting appointment · Bayside Club/ });
  expect(button).toHaveTextContent("SR-0002");
  expect(screen.getByRole("button", { name: /Work period · Dock/ })).toBeInTheDocument();
  button.click();
  expect(onOpen).toHaveBeenCalledWith("a", "one");
});

it("purges appointments when an entity is no longer authorised", async () => {
  const api = {
    assignedSchedule: vi
      .fn()
      .mockResolvedValue([
        entry("one", "a", "Allowed client"),
        entry("two", "b", "Revoked client"),
      ]),
  };
  const { rerender } = render(view(api, ["a", "b"]));
  expect(await screen.findByRole("button", { name: /Revoked client/ })).toBeInTheDocument();
  rerender(view(api, ["a"]));
  await waitFor(() =>
    expect(screen.queryByRole("button", { name: /Revoked client/ })).not.toBeInTheDocument(),
  );
  expect(await screen.findByRole("button", { name: /Allowed client/ })).toBeInTheDocument();
});

it("shows nothing when no appointment is assigned", async () => {
  const api = { assignedSchedule: vi.fn().mockResolvedValue([]) };
  render(view(api, ["a"]));
  await waitFor(() => expect(api.assignedSchedule).toHaveBeenCalled());
  expect(screen.queryByRole("heading", { name: "Scheduled for you" })).not.toBeInTheDocument();
});
