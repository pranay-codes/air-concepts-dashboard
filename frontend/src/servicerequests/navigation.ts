import { createContext } from "react";
import type { RequestDetail } from "./contracts";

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
  /** The visit date the customer asked for (yyyy-mm-dd), which the schedule starts from. */
  preferredDate: string | null;
};

/** What a schedule takes from a request, wherever the booking is started. */
export function requestBooking({ summary, ...detail }: RequestDetail): RequestBooking {
  return {
    requestId: summary.id,
    reference: summary.reference,
    entityId: summary.entityId,
    customerName: summary.customerName,
    contactDetails: detail.contactDetails,
    siteAddress: summary.siteAddress,
    description: summary.issueDescription,
    contact: detail.contact
      ? { id: detail.contact.id, name: detail.contact.name ?? summary.customerName }
      : null,
    preferredDate: detail.preferredDate ?? null,
  };
}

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
