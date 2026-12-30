import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import type { DashboardApi } from "../api/dashboard";
import { isInvoiceReview, type VworkJob } from "./contracts";
import { InvoiceDialog } from "./InvoiceDialog";

it("FR-02 creates a booking's unpriced draft without asking for billing details", async () => {
  const review = {
    jobId: "77",
    source: "BOOKING",
    billingRequired: false,
    customer: "Kiwi Cafe",
    reference: "SR-0001-1a2b3c4d",
    lineCount: 1,
    fingerprint: "a".repeat(64),
  };
  expect(isInvoiceReview(review)).toBe(true);
  const api = {
    reviewVworkJobInvoice: vi.fn().mockResolvedValue(review),
    createVworkJobInvoice: vi.fn().mockResolvedValue({ operationId: "o", outcome: "CREATED" }),
  };
  const onDone = vi.fn();
  const job = { id: "77", entityId: "a", entityName: "A", version: 3, customerName: "Kiwi Cafe" };
  render(
    <InvoiceDialog
      api={api as unknown as DashboardApi}
      job={job as unknown as VworkJob}
      onClose={vi.fn()}
      onDone={onDone}
      onAccessDenied={vi.fn()}
    />,
  );
  expect(await screen.findByText(/Not priced/)).toBeInTheDocument();
  expect(screen.queryByText("Billing details")).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Create draft invoice" }));
  await waitFor(() => expect(onDone).toHaveBeenCalledWith("CREATED"));
  expect(api.createVworkJobInvoice.mock.calls[0]![2]).toEqual({
    version: 3,
    fingerprint: "a".repeat(64),
  });
});
