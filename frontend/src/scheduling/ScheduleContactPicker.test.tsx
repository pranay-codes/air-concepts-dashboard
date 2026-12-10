import { fireEvent, render, screen, waitFor, act } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { ScheduleContactPicker } from "./ScheduleContactPicker";
import type { DashboardApi } from "../api/dashboard";

const profile = {
  id: "contact",
  entityId: "a",
  name: "Customer",
  contactDetails: "Alex · 021 000",
  streetAddress: "1 Test Street Auckland",
  postalAddress: "PO Box 1",
  fetchedAt: "2026-12-10T00:00:00Z",
};
it("selects a same-entity Xero contact and returns its typed addresses", async () => {
  const api = {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "contact", name: "Customer" }]),
    resolveScheduleContact: vi.fn().mockResolvedValue(profile),
  };
  const onChoose = vi.fn();
  render(
    <ScheduleContactPicker
      api={api as unknown as DashboardApi}
      entityId="a"
      selected={null}
      onChoose={onChoose}
      onUnlink={vi.fn()}
      onAccessDenied={vi.fn()}
      onResolving={vi.fn()}
    />,
  );
  fireEvent.change(screen.getByRole("combobox", { name: "Search Xero contacts (optional)" }), {
    target: { value: "Customer" },
  });
  fireEvent.click(await screen.findByRole("option", { name: "Customer" }));
  await waitFor(() => expect(onChoose).toHaveBeenCalledWith(profile));
  expect(api.resolveScheduleContact).toHaveBeenCalledWith("a", "contact", expect.any(AbortSignal));
});
it("ignores a late contact response after the entity changes", async () => {
  let resolve: (value: typeof profile) => void = () => {};
  const onChoose = vi.fn();
  const onAccessDenied = vi.fn();
  const onResolving = vi.fn();
  const onUnlink = vi.fn();
  const api = {
    searchScheduleContacts: vi.fn().mockResolvedValue([{ id: "contact", name: "Customer" }]),
    resolveScheduleContact: vi.fn().mockReturnValue(
      new Promise((r) => {
        resolve = r;
      }),
    ),
  };
  const view = (entityId: string) => (
    <ScheduleContactPicker
      api={api as unknown as DashboardApi}
      entityId={entityId}
      selected={null}
      onChoose={onChoose}
      onUnlink={onUnlink}
      onAccessDenied={onAccessDenied}
      onResolving={onResolving}
    />
  );
  const { rerender } = render(view("a"));
  fireEvent.change(screen.getByRole("combobox", { name: "Search Xero contacts (optional)" }), {
    target: { value: "Customer" },
  });
  fireEvent.click(await screen.findByRole("option", { name: "Customer" }));
  rerender(view("b"));
  await act(async () => resolve(profile));
  expect(onChoose).not.toHaveBeenCalled();
});
