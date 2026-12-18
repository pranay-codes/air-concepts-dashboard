import { createContext } from "react";

/**
 * Opens an invoice's details page. Provided by the workspace only when the user may read invoices; callers
 * resolve an invoice by its entity and unique ID, never by its number, which different entities can share.
 */
export type InvoiceNavigation = {
  openInvoice(entityId: string, invoiceId: string): void;
};

export const InvoiceNavigationContext = createContext<InvoiceNavigation | null>(null);
