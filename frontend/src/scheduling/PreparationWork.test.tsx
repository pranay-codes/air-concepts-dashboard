import { render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { PreparationWork } from "./PreparationWork";
import type { DashboardApi } from "../api/dashboard";

it("AC-02 purges quote preparation tasks when an entity is no longer authorised", async () => {
  const api = {
    preparationTasks: vi.fn().mockResolvedValue([
      {
        entryId: "one",
        entityId: "a",
        entityName: "A",
        customerName: "Allowed client",
        description: "Visit",
        startsAt: "2026-12-01T00:00Z",
      },
      {
        entryId: "two",
        entityId: "b",
        entityName: "B",
        customerName: "Revoked client",
        description: "Visit",
        startsAt: "2026-12-01T00:00Z",
      },
    ]),
  };
  const onOpen = vi.fn();
  const onAccessDenied = vi.fn();
  const { rerender } = render(
    <PreparationWork
      api={api as unknown as DashboardApi}
      subject="me"
      entityId={null}
      allowedEntities={["a", "b"]}
      onAccessDenied={onAccessDenied}
      onOpen={onOpen}
    />,
  );
  expect(await screen.findByRole("button", { name: /Revoked client/ })).toBeInTheDocument();
  rerender(
    <PreparationWork
      api={api as unknown as DashboardApi}
      subject="me"
      entityId={null}
      allowedEntities={["a"]}
      onAccessDenied={onAccessDenied}
      onOpen={onOpen}
    />,
  );
  await waitFor(() =>
    expect(screen.queryByRole("button", { name: /Revoked client/ })).not.toBeInTheDocument(),
  );
  expect(await screen.findByRole("button", { name: /Allowed client/ })).toBeInTheDocument();
});

it("DEF-003 warns that an uncertain Xero outcome needs checking before another quote", async () => {
  const api = {
    preparationTasks: vi.fn().mockResolvedValue([
      {
        entryId: "one",
        entityId: "a",
        entityName: "A",
        customerName: "Customer",
        description: "Visit",
        startsAt: "2026-12-01T00:00Z",
        draftQuoteStatus: "UNKNOWN",
      },
    ]),
  };
  render(
    <PreparationWork
      api={api as unknown as DashboardApi}
      subject="me"
      entityId="a"
      allowedEntities={["a"]}
      onAccessDenied={vi.fn()}
      onOpen={vi.fn()}
    />,
  );
  expect(await screen.findByRole("alert")).toHaveTextContent(/did not confirm.*check Xero/i);
});
