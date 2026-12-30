import { isRecord } from "../api/client";
import { isUuid } from "../api/contracts";
import type { components } from "../api/generated/schema";

type Schemas = components["schemas"];

export type VworkJob = Schemas["VworkJob"];
export type VworkJobNote = Schemas["VworkJobNote"];
export type VworkJobDetail = Schemas["VworkJobDetail"];
export type VworkJobPage = Schemas["VworkJobPage"];
export type MarkSummary = Schemas["MarkInvoicedSummary"];
export type InvoiceReview = Schemas["VworkJobInvoiceReview"];
export type InvoiceResult = Schemas["VworkJobInvoiceResult"];
export type Billing = Schemas["VworkJobBilling"];
export type ContactOption = Schemas["XeroContactOption"];

export type Tab = "ALL" | "COMPLETED_NOT_INVOICED" | "INVOICE_CREATED_NOT_SENT" | "INVOICED";
export type InvoicingStatus =
  | "NOT_COMPLETED"
  | "READY_TO_INVOICE"
  | "INVOICE_CREATED"
  | "INVOICED"
  | "NEEDS_REVIEW"
  | "NO_INVOICE_NEEDED";
export type VworkJobQuery = {
  tab: Tab;
  invoicingStatus?: InvoicingStatus;
  vworkStatus?: string;
  search?: string;
  sort?: "COMPLETED_AT" | "SCHEDULED_START" | "REFERENCE" | "CUSTOMER" | "UPDATED";
  direction?: "ASC" | "DESC";
  page?: number;
  pageSize?: number;
};

export const invoicingStatuses = new Set<string>([
  "RESTRICTED",
  "NOT_COMPLETED",
  "READY_TO_INVOICE",
  "INVOICE_CREATED",
  "INVOICED",
  "NEEDS_REVIEW",
  "NO_INVOICE_NEEDED",
]);
export const vworkStatuses = [
  "UNASSIGNED",
  "UNPUBLISHED",
  "DRAFT",
  "PENDING",
  "DECLINED",
  "ASSIGNED",
  "POSTPONED",
  "STARTED",
  "PAUSED",
  "CANCELED",
  "COMPLETED",
] as const;
const noteStatuses = new Set(["PENDING", "POSTED", "FAILED", "UNKNOWN"]);
const nextActions = new Set(["READY_TO_INVOICE", "REVIEW_AND_SEND", "REVIEW_INVOICE_MATCH"]);

const int = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v >= 0;
const optionalText = (v: unknown) => v === undefined || typeof v === "string";
const optionalTime = (v: unknown) =>
  v === undefined || (typeof v === "string" && Number.isFinite(Date.parse(v)));
const money = (v: unknown) =>
  v === undefined || (typeof v === "string" && /^[+-]?\d+(?:\.\d+)?$/.test(v));
const staff = (v: unknown) =>
  v === undefined || (isRecord(v) && isUuid(v.id) && typeof v.displayName === "string");

export function isVworkNote(v: unknown): v is VworkJobNote {
  return (
    isRecord(v) &&
    isUuid(v.id) &&
    typeof v.kind === "string" &&
    ["DRAFT_CREATED", "INVOICED", "MARKED_INVOICED"].includes(v.kind) &&
    typeof v.status === "string" &&
    noteStatuses.has(v.status) &&
    int(v.attempts) &&
    typeof v.body === "string" &&
    optionalText(v.error) &&
    optionalTime(v.postedAt) &&
    optionalTime(v.nextAttemptAt)
  );
}
export function isVworkJob(v: unknown): v is VworkJob {
  return (
    isRecord(v) &&
    typeof v.id === "string" &&
    /^[A-Za-z0-9_-]{1,120}$/.test(v.id) &&
    isUuid(v.entityId) &&
    typeof v.entityName === "string" &&
    typeof v.vworkStatus === "string" &&
    typeof v.deleted === "boolean" &&
    typeof v.invoicingStatus === "string" &&
    invoicingStatuses.has(v.invoicingStatus) &&
    (v.nextAction === undefined ||
      (typeof v.nextAction === "string" && nextActions.has(v.nextAction))) &&
    typeof v.historic === "boolean" &&
    typeof v.syncedAt === "string" &&
    Number.isFinite(Date.parse(v.syncedAt)) &&
    int(v.version) &&
    optionalText(v.reference) &&
    optionalText(v.customerName) &&
    optionalText(v.description) &&
    optionalText(v.workerName) &&
    optionalText(v.reviewReason) &&
    optionalText(v.noInvoiceReason) &&
    optionalText(v.vworkUrl) &&
    optionalTime(v.scheduledStart) &&
    optionalTime(v.completedAt) &&
    staff(v.owner) &&
    (v.note === undefined || isVworkNote(v.note)) &&
    (v.quote === undefined ||
      (isRecord(v.quote) &&
        isUuid(v.quote.workItemId) &&
        isUuid(v.quote.xeroQuoteId) &&
        typeof v.quote.quoteNumber === "string" &&
        typeof v.quote.xeroQuoteStatus === "string" &&
        typeof v.quote.workflowStage === "string" &&
        optionalText(v.quote.url))) &&
    (v.invoice === undefined ||
      (isRecord(v.invoice) &&
        isUuid(v.invoice.xeroInvoiceId) &&
        optionalText(v.invoice.number) &&
        optionalText(v.invoice.status) &&
        optionalText(v.invoice.url) &&
        money(v.invoice.total) &&
        money(v.invoice.amountDue)))
  );
}
export function isVworkJobPage(v: unknown): v is VworkJobPage {
  return (
    isRecord(v) &&
    Array.isArray(v.items) &&
    v.items.every(isVworkJob) &&
    int(v.page) &&
    v.page >= 1 &&
    int(v.pageSize) &&
    v.pageSize >= 1 &&
    v.pageSize <= 100 &&
    int(v.pageCount) &&
    int(v.itemCount) &&
    v.items.length <= v.pageSize &&
    new Set(v.items.map((job: VworkJob) => job.id)).size === v.items.length &&
    typeof v.generatedAt === "string"
  );
}
export function isVworkJobDetail(v: unknown): v is VworkJobDetail {
  return (
    isRecord(v) &&
    isVworkJob(v.job) &&
    Array.isArray(v.notes) &&
    v.notes.every(isVworkNote) &&
    (v.jobSheet == null ||
      (isRecord(v.jobSheet) &&
        typeof v.jobSheet.status === "string" &&
        ["PENDING", "ATTACHED", "FAILED", "UNKNOWN"].includes(v.jobSheet.status) &&
        typeof v.jobSheet.retryScheduled === "boolean" &&
        (v.jobSheet.error === null || optionalText(v.jobSheet.error)))) &&
    Array.isArray(v.events) &&
    v.events.every(
      (event: unknown) =>
        isRecord(event) &&
        int(event.id) &&
        typeof event.at === "string" &&
        typeof event.source === "string" &&
        typeof event.eventType === "string" &&
        optionalText(event.result) &&
        staff(event.actor),
    )
  );
}
export function isMarkSummary(v: unknown): v is MarkSummary {
  return (
    isRecord(v) &&
    int(v.selected) &&
    int(v.updated) &&
    int(v.alreadyInvoiced) &&
    int(v.needsReview) &&
    int(v.failed) &&
    Array.isArray(v.results) &&
    v.results.length === v.selected &&
    v.results.every(
      (result: unknown) =>
        isRecord(result) &&
        typeof result.jobId === "string" &&
        typeof result.outcome === "string" &&
        ["UPDATED", "ALREADY_INVOICED", "NEEDS_REVIEW", "FAILED"].includes(result.outcome) &&
        optionalText(result.reason) &&
        optionalText(result.reference),
    ) &&
    v.updated + v.alreadyInvoiced + v.needsReview + v.failed === v.selected
  );
}
export function isInvoiceReview(v: unknown): v is InvoiceReview {
  return (
    isRecord(v) &&
    typeof v.jobId === "string" &&
    (v.source === "QUOTE" || v.source === "BILLING" || v.source === "BOOKING") &&
    typeof v.billingRequired === "boolean" &&
    optionalText(v.customer) &&
    optionalText(v.reference) &&
    optionalText(v.quoteNumber) &&
    money(v.total) &&
    (v.fingerprint === undefined ||
      (typeof v.fingerprint === "string" && /^[0-9a-f]{64}$/.test(v.fingerprint)))
  );
}
export function isInvoiceResult(v: unknown): v is InvoiceResult {
  return (
    isRecord(v) &&
    isUuid(v.operationId) &&
    (v.outcome === "CREATED" || v.outcome === "LINKED_EXISTING")
  );
}
export function isContactOptions(v: unknown): v is ContactOption[] {
  return (
    Array.isArray(v) &&
    v.length <= 20 &&
    v.every((c) => isRecord(c) && isUuid(c.id) && typeof c.name === "string" && c.name.length > 0)
  );
}

export const tabLabels: Record<Tab, string> = {
  ALL: "All Jobs",
  COMPLETED_NOT_INVOICED: "Completed, Not Invoiced",
  INVOICE_CREATED_NOT_SENT: "Invoice Created — Not Sent",
  INVOICED: "Invoiced",
};
export const invoicingLabels: Record<InvoicingStatus, string> = {
  NOT_COMPLETED: "Not completed",
  READY_TO_INVOICE: "Ready to Invoice",
  INVOICE_CREATED: "Invoice Created",
  INVOICED: "Invoiced",
  NEEDS_REVIEW: "Needs review",
  NO_INVOICE_NEEDED: "No invoice needed",
};
export const nextActionLabels: Record<string, string> = {
  READY_TO_INVOICE: "Ready to Invoice",
  REVIEW_AND_SEND: "Review and Send Invoice",
  REVIEW_INVOICE_MATCH: "Review Invoice Match",
};
export const vworkStatusLabels: Record<string, string> = {
  UNASSIGNED: "Unassigned",
  UNPUBLISHED: "Unpublished",
  DRAFT: "Draft",
  PENDING: "Pending",
  DECLINED: "Declined",
  ASSIGNED: "Assigned",
  POSTPONED: "Postponed",
  STARTED: "Started",
  PAUSED: "Paused",
  CANCELED: "Cancelled",
  COMPLETED: "Completed",
};
export const noteStatusLabels: Record<string, string> = {
  PENDING: "Waiting to send",
  POSTED: "Sent to vWork",
  FAILED: "Failed — retry",
  UNKNOWN: "Unconfirmed — retry",
};
const reviewReasons: Record<string, string> = {
  INVOICE_MULTIPLE_MATCHES: "More than one Xero invoice matches this job.",
  INVOICE_VOIDED: "The linked invoice was voided in Xero.",
  INVOICE_DELETED: "The linked invoice was deleted in Xero.",
  INVOICE_LINKED_ELSEWHERE: "The matching invoice is already linked to another job.",
  INVOICE_NOT_LINKED: "This job was invoiced but no Xero invoice is linked.",
  NO_FINANCIAL_ADMIN: "No active Financial admin is set for this entity.",
  INVOICE_CHECK_UNAVAILABLE: "Xero could not be checked yet. It will be checked again.",
  XERO_NOT_CONNECTED: "Xero is not connected for this entity.",
};
export function reviewReasonLabel(code: string | undefined): string | null {
  return code ? (reviewReasons[code] ?? "This job needs review.") : null;
}
export const markReasonLabels: Record<string, string> = {
  JOB_NOT_COMPLETED: "The job is not completed.",
  JOB_NOT_FOUND: "The job was not found.",
  NO_INVOICE_NEEDED: "The job is marked as needing no invoice.",
  NO_INVOICE_FOUND: "No Xero invoice was found.",
  INVOICE_NOT_SENT: "The invoice has not been sent.",
  INVOICE_MULTIPLE_MATCHES: "More than one Xero invoice matches.",
  INVOICE_VOIDED: "The invoice was voided in Xero.",
  INVOICE_DELETED: "The invoice was deleted in Xero.",
  INVOICE_LINKED_ELSEWHERE: "The invoice is linked to another job.",
  INVOICE_CHECK_UNAVAILABLE: "Xero could not be checked.",
  XERO_NOT_CONNECTED: "Xero is not connected.",
  XERO_RECONNECT_REQUIRED: "Xero needs to be reconnected.",
  MARKED_MANUALLY: "Marked as Invoiced without a sent Xero invoice.",
  NOTE_FAILED: "Invoiced, but the vWork note failed. Retry the note.",
  NOTE_PENDING: "Invoiced. The vWork note will be sent when notes are enabled.",
  VWORK_JOB_CHANGED: "The job changed. Try again.",
  UNEXPECTED_ERROR: "Something went wrong. Try again.",
};
