/** QV-03 and QV-04: a quote as Xero holds it, with the records linked to it. */
import { isRecord } from "../api/client";
import type { QuotePreparation } from "./SavedQuoteDetails";
import type { LineValue } from "./lines";

export type QuoteDocumentLine = {
  lineItemId?: string | null;
  description: string;
  quantity?: number | null;
  unitAmount?: number | null;
  lineAmount?: number | null;
};
export type QuoteBasis = "EXCLUSIVE" | "INCLUSIVE" | "NOTAX";
export type QuoteDocumentData = {
  itemId: string;
  number: string;
  status: string;
  customerName?: string | null;
  billingAddress?: string | null;
  streetAddress?: string | null;
  siteAddress?: string | null;
  addressesUnavailable: boolean;
  date?: string | null;
  expiryDate?: string | null;
  assignedUser?: string | null;
  appointments: { id: string; kind: string; status: string; startsAt: string }[];
  invoice?: { id: string; number?: string | null; status?: string | null } | null;
  currency?: string | null;
  lineAmountTypes?: QuoteBasis | null;
  lines: QuoteDocumentLine[];
  subTotal?: number | null;
  totalTax?: number | null;
  total?: number | null;
  revision: string;
  editable: boolean;
  blockedReason?: string | null;
  visits: QuotePreparation[];
};
export type QuoteDocumentSave = {
  operationId: string;
  revision: string;
  expiryDate: string;
  lines: {
    lineItemId?: string;
    description: string;
    quantity: number | null;
    unitAmount: number | null;
  }[];
};

export const isQuoteDocument = (v: unknown): v is QuoteDocumentData =>
  isRecord(v) &&
  typeof v.itemId === "string" &&
  typeof v.number === "string" &&
  typeof v.status === "string" &&
  typeof v.revision === "string" &&
  typeof v.editable === "boolean" &&
  Array.isArray(v.lines) &&
  v.lines.every((line) => isRecord(line) && typeof line.description === "string") &&
  Array.isArray(v.appointments) &&
  Array.isArray(v.visits);

export type EditLine = LineValue & { lineItemId?: string };

/** Visit lines whose description is not on the quote yet (QV-06). */
export function linesNotOnQuote(document: QuoteDocumentData) {
  const text = (value: string) => value.replace(/\r\n/g, "\n").trim();
  const quoted = new Set(document.lines.map((line) => text(line.description)));
  return document.visits.flatMap((visit) =>
    visit.lines.filter((line) => !quoted.has(text(line.description))),
  );
}
