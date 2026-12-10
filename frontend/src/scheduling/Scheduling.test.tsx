import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import Scheduling from "./Scheduling";
import type { DashboardApi } from "../api/dashboard";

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
