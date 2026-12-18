import { createContext } from "react";

/** The request details a new assessment appointment starts with (SR-FR-12). */
export type RequestBooking = {
  requestId: string;
  reference: string;
  entityId: string;
  customerName: string;
  contactDetails: string;
  siteAddress: string;
  description: string;
  contact: { id: string; name: string } | null;
};

/**
 * Links between a request and the pages that hold its records. Provided by the workspace; pages rendered
 * without it simply show no request links.
 */
export type RequestNavigation = {
  openRequest(entityId: string, requestId: string): void;
  openQuote(entityId: string, itemId: string): void;
  openSchedule?(entityId: string, entryId: string): void;
};

export const RequestNavigationContext = createContext<RequestNavigation | null>(null);
