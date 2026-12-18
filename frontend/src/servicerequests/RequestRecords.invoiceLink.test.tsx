import { fireEvent, render, screen } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import { InvoiceNavigationContext } from "../invoices/navigation";
import { RequestRecords } from "./RequestRecords";
import { detail } from "./testData";

const INVOICE_ID = "00000000-0000-4000-8000-0000000000a1";
const job = {
  id: "j1",
  vworkJobId: "8001",
  reference: "QU-0064",
  vworkStatus: "completed",
  invoicingStatus: "INVOICE_CREATED",
  scheduled: true,
  workerName: "Charitha",
  invoiceNumber: "INV-0081",
  invoiceStatus: "DRAFT",
  invoiceUrl: "https://go.xero.com/app/invoicing/edit/x",
  invoiceId: INVOICE_ID,
};

function show(jobs: unknown[], openInvoice = vi.fn()) {
  render(
    <InvoiceNavigationContext.Provider value={{ openInvoice }}>
      <RequestRecords
        detail={{ ...detail, jobs } as never}
        timeline={{ items: [], truncated: false }}
        busy={false}
        onUnlink={vi.fn()}
        onOpenQuote={vi.fn()}
        onOpenVworkJob={vi.fn()}
        onOpenSchedule={vi.fn()}
        onOpenRequest={vi.fn()}
      />
    </InvoiceNavigationContext.Provider>,
  );
  return openInvoice;
}

test("INV-NAV-01 the invoice number opens the invoice by entity and invoice ID, with its status", () => {
  const openInvoice = show([job]);
  fireEvent.click(screen.getByRole("button", { name: "Open invoice INV-0081" }));
  expect(openInvoice).toHaveBeenCalledWith(detail.summary.entityId, INVOICE_ID);
  expect(screen.getByText("Draft")).toHaveClass("badge");
  expect(screen.getByRole("link", { name: /Edit in Xero.*invoice INV-0081/ })).toBeInTheDocument();
});

test("INV-NAV-04 an invoice without a dashboard ID stays plain text rather than a dead link", () => {
  show([{ ...job, invoiceId: null, invoiceUrl: null }]);
  expect(screen.queryByRole("button", { name: /Open invoice/ })).not.toBeInTheDocument();
  expect(screen.getByText(/INV-0081/)).toBeInTheDocument();
});
