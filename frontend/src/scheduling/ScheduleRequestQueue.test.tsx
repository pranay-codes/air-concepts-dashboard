import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { fakeApi } from "../servicerequests/testData";
import { ScheduleRequestQueue } from "./ScheduleRequestQueue";

it("SR-FR-12 loads unscheduled requests within the selected entity and opens the linked assessment", async () => {
  const { api, serviceRequests } = fakeApi();
  const onChoose = vi.fn();
  render(
    <ScheduleRequestQueue
      api={api}
      entityId="a"
      revision={0}
      onChoose={onChoose}
      onAccessDenied={vi.fn()}
    />,
  );
  fireEvent.click(await screen.findByRole("button", { name: /Kiwi Cafe/ }));
  await waitFor(() =>
    expect(onChoose).toHaveBeenCalledWith(
      expect.objectContaining({ requestId: "r1", entityId: "a" }),
    ),
  );
  expect(serviceRequests.list).toHaveBeenCalledWith(
    expect.objectContaining({ entityId: "a", filter: "UNSCHEDULED" }),
    expect.any(AbortSignal),
  );
});

it("SR-FR-12 rejects a request returned from a different entity", async () => {
  const { api, serviceRequests } = fakeApi();
  serviceRequests.get.mockResolvedValue({
    ...(await serviceRequests.get()),
    summary: { ...(await serviceRequests.get()).summary, entityId: "b" },
  });
  const onChoose = vi.fn();
  render(
    <ScheduleRequestQueue
      api={api}
      entityId="a"
      revision={0}
      onChoose={onChoose}
      onAccessDenied={vi.fn()}
    />,
  );
  fireEvent.click(await screen.findByRole("button", { name: /Kiwi Cafe/ }));
  await screen.findByRole("alert");
  expect(onChoose).not.toHaveBeenCalled();
});

it("DEF-001 exposes a draggable request without losing its accessible booking action", async () => {
  const { api } = fakeApi();
  render(
    <ScheduleRequestQueue
      api={api}
      entityId="a"
      revision={0}
      onChoose={vi.fn()}
      onAccessDenied={vi.fn()}
    />,
  );
  const button = await screen.findByRole("button", { name: /Kiwi Cafe/ });
  expect(button).toHaveAttribute("draggable", "true");
  const setData = vi.fn();
  fireEvent.dragStart(button, { dataTransfer: { setData } });
  expect(setData).toHaveBeenCalledWith(
    "application/x-schedule-request",
    JSON.stringify({ id: "r1", entityId: "a" }),
  );
});
