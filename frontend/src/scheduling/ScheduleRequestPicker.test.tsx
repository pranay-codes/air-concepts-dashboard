import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import type { DashboardApi } from "../api/dashboard";
import { ScheduleRequestPicker } from "./ScheduleRequestPicker";

const summary = {
  id: "r1",
  entityId: "a",
  entityName: "A",
  reference: "SR-0001",
  customerName: "Kiwi Cafe",
  siteAddress: "1 Queen Street",
  issueDescription: "Heat pump not cooling",
};
const detail = {
  summary,
  contactDetails: "Sam · 021 000 000",
  contact: { id: "xc", name: "Kiwi Cafe Ltd", xeroUrl: null },
};
const label = "Search service requests";

function setup(entityId = "a") {
  const serviceRequests = {
    list: vi.fn().mockResolvedValue({ items: [summary], page: 1, more: false, counts: {} }),
    get: vi.fn().mockResolvedValue(detail),
  };
  const props = {
    api: { serviceRequests } as unknown as DashboardApi,
    selected: null,
    onChoose: vi.fn(),
    onUnlink: vi.fn(),
    onAccessDenied: vi.fn(),
    onResolving: vi.fn(),
  };
  const view = (id: string) => <ScheduleRequestPicker {...props} entityId={id} />;
  return { serviceRequests, props, view, ...render(view(entityId)) };
}

it("SR-FR-12 searches only open requests of the entity and returns the request's details", async () => {
  const { serviceRequests, props } = setup();
  fireEvent.change(screen.getByRole("combobox", { name: label }), { target: { value: "Kiwi" } });
  fireEvent.click(await screen.findByRole("option", { name: /SR-0001/ }));
  await waitFor(() => expect(props.onChoose).toHaveBeenCalled());
  expect(serviceRequests.list).toHaveBeenCalledWith(
    expect.objectContaining({ entityId: "a", filter: "OPEN", search: "Kiwi" }),
    expect.any(AbortSignal),
  );
  expect(serviceRequests.get).toHaveBeenCalledWith("r1", expect.any(AbortSignal));
  expect(props.onChoose).toHaveBeenCalledWith({
    requestId: "r1",
    reference: "SR-0001",
    entityId: "a",
    customerName: "Kiwi Cafe",
    contactDetails: "Sam · 021 000 000",
    preferredDate: null,
    siteAddress: "1 Queen Street",
    description: "Heat pump not cooling",
    contact: { id: "xc", name: "Kiwi Cafe Ltd" },
  });
});

it("does not search for a single character", async () => {
  const { serviceRequests } = setup();
  fireEvent.change(screen.getByRole("combobox", { name: label }), { target: { value: "K" } });
  expect(await screen.findByText("Type at least 2 characters.")).toBeInTheDocument();
  expect(serviceRequests.list).not.toHaveBeenCalled();
});

it("says so when no open request matches", async () => {
  const { serviceRequests } = setup();
  serviceRequests.list.mockResolvedValue({ items: [], page: 1, more: false, counts: {} });
  fireEvent.change(screen.getByRole("combobox", { name: label }), { target: { value: "Nobody" } });
  expect(await screen.findByText(/No open service requests match/)).toBeInTheDocument();
});

it("shows the linked request and lets it be removed", () => {
  const { props } = setup();
  render(
    <ScheduleRequestPicker {...props} entityId="a" selected={{ id: "r1", reference: "SR-0001" }} />,
  );
  expect(screen.getByText("SR-0001")).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Remove request link" }));
  expect(props.onUnlink).toHaveBeenCalled();
});

it("ignores a late request response after the entity changes", async () => {
  let resolve: (value: typeof detail) => void = () => {};
  const { serviceRequests, props, view, rerender } = setup();
  serviceRequests.get.mockReturnValue(
    new Promise((r) => {
      resolve = r;
    }),
  );
  fireEvent.change(screen.getByRole("combobox", { name: label }), { target: { value: "Kiwi" } });
  fireEvent.click(await screen.findByRole("option", { name: /SR-0001/ }));
  rerender(view("b"));
  await act(async () => resolve(detail));
  expect(props.onChoose).not.toHaveBeenCalled();
});

it("refuses a request that belongs to another entity", async () => {
  const { serviceRequests, props } = setup();
  serviceRequests.get.mockResolvedValue({ ...detail, summary: { ...summary, entityId: "b" } });
  fireEvent.change(screen.getByRole("combobox", { name: label }), { target: { value: "Kiwi" } });
  fireEvent.click(await screen.findByRole("option", { name: /SR-0001/ }));
  await waitFor(() => expect(screen.getByRole("alert")).toBeInTheDocument());
  expect(props.onChoose).not.toHaveBeenCalled();
});
