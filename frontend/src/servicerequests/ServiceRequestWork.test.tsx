import { fireEvent, render, screen } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import { RequestNavigationContext } from "./navigation";
import { RequestChip } from "./RequestChip";
import { ServiceRequestWork } from "./ServiceRequestWork";
import { fakeApi, summary } from "./testData";

test("SR-FR-20 lists the requests waiting on the user and opens one", () => {
  const onOpen = vi.fn();
  render(<ServiceRequestWork items={[summary]} truncated={false} onOpen={onOpen} />);
  expect(
    screen.getByRole("heading", { name: "Service requests waiting on you" }),
  ).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: /SR-0001 · Kiwi Cafe/ }));
  expect(onOpen).toHaveBeenCalledWith("a", "r1");
});

test("SR-FR-20 takes no space when nothing is waiting", () => {
  const { container } = render(
    <ServiceRequestWork items={[]} truncated={false} onOpen={vi.fn()} />,
  );
  expect(container).toBeEmptyDOMElement();
});

test("SR-FR-05 a quote or job on a request links back to it", async () => {
  const openRequest = vi.fn();
  const { api, serviceRequests } = fakeApi({
    recordLink: vi.fn().mockResolvedValue({
      recordId: "q1",
      externalId: "q1",
      type: "QUOTE",
      requestId: "r1",
      reference: "SR-0001",
      customerName: "Kiwi Cafe",
      canLink: false,
    }),
  });
  render(
    <RequestNavigationContext.Provider value={{ openRequest, openQuote: vi.fn() }}>
      <RequestChip api={api} entityId="a" type="QUOTE" recordId="q1" />
    </RequestNavigationContext.Provider>,
  );
  fireEvent.click(await screen.findByRole("button", { name: "SR-0001" }));
  expect(openRequest).toHaveBeenCalledWith("a", "r1");
  expect(serviceRequests.recordLink).toHaveBeenCalledWith("a", "QUOTE", "q1", expect.anything());
});

test("a record shows nothing about requests outside the workspace", () => {
  const { api, serviceRequests } = fakeApi();
  const { container } = render(<RequestChip api={api} entityId="a" type="JOB" recordId="8001" />);
  expect(container).toBeEmptyDOMElement();
  expect(serviceRequests.recordLink).not.toHaveBeenCalled();
});
