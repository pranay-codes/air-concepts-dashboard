import type {
  CloseReason,
  RecordType,
  RequestAction,
  RequestFlag,
  RequestSource,
  RequestStatus,
  RequestSummary,
} from "./contracts";

export const statusLabels: Record<RequestStatus, string> = {
  NEW: "New",
  ASSESSMENT_SCHEDULED: "Assessment booked",
  AWAITING_QUOTE: "Awaiting quote",
  QUOTE_OUT: "Quote with customer",
  QUOTE_DECISION: "Quote needs a decision",
  JOB_TO_CREATE: "Job to create",
  JOB_TO_SCHEDULE: "Job to schedule",
  JOB_SCHEDULED: "Job scheduled",
  READY_TO_INVOICE: "Ready to invoice",
  INVOICE_DRAFT: "Invoice in draft",
  INVOICED: "Invoiced, awaiting payment",
  CLOSURE_TO_CONFIRM: "Closure to confirm",
  PAID: "Paid",
  CLOSED: "Closed",
};

export const actionLabels: Record<RequestAction, string> = {
  ARRANGE_ASSESSMENT: "Arrange an assessment",
  BOOK_VISIT: "Book another visit",
  COMPLETE_VISIT: "Complete the visit",
  PREPARE_QUOTE: "Prepare and send the quote",
  FOLLOW_UP_QUOTE: "Follow up the quote",
  DECIDE_QUOTE: "Decide what happens to the quote",
  CREATE_JOB: "Create the vWork job",
  SCHEDULE_JOB: "Schedule the job",
  COMPLETE_JOB: "Complete the job",
  CREATE_INVOICE: "Create the invoice",
  REVIEW_INVOICE: "Review the invoice",
  SEND_INVOICE: "Approve and send the invoice in Xero",
  AWAIT_PAYMENT: "Waiting for payment",
  CONFIRM_CLOSE: "Confirm and close",
  CLOSE_REQUEST: "Close request",
  NONE: "No further action",
};

export const flagLabels: Record<RequestFlag, string> = {
  UNASSIGNED: "Unassigned",
  QUOTE_DECISION_NEEDED: "Quote decision needed",
  CHARGEABLE_VISIT: "Chargeable visit: invoice in Xero",
  INVOICE_NEEDS_REVIEW: "Invoice needs review",
  VWORK_JOB_CANCELLED: "vWork job cancelled",
  OVERDUE: "Overdue",
};

export const closeReasonLabels: Record<CloseReason, string> = {
  PAID: "Paid",
  RESOLVED: "Resolved on site",
  NO_QUOTE_NEEDED: "No quote needed",
  CUSTOMER_DECLINED: "Customer declined",
  LOST: "Lost",
  DUPLICATE: "Duplicate",
  OTHER: "Other",
};

export const sourceLabels: Record<RequestSource, string> = {
  PHONE: "Phone",
  EMAIL: "Email",
  WALK_IN: "Walk-in",
  OTHER: "Other",
};

export const recordTypeLabels: Record<RecordType, string> = {
  APPOINTMENT: "Appointment",
  QUOTE: "Xero quote",
  JOB: "vWork job",
};

export const outcomeLabels: Record<string, string> = {
  QUOTE_NEEDED: "Quote needed",
  RESOLVED_ON_SITE: "Resolved on site",
  NO_QUOTE_NEEDED: "No quote needed",
  FURTHER_VISIT: "Further visit needed",
  CUSTOMER_DECLINED: "Customer declined",
};

/** Turns a stored code such as QUOTE_LINKED into "Quote linked". */
export const sentence = (code: string) =>
  code.charAt(0) + code.slice(1).toLowerCase().replaceAll("_", " ");

export const who = (request: Pick<RequestSummary, "actionOwner" | "status">) =>
  request.status === "CLOSED" ? "No one" : (request.actionOwner?.name ?? "Unassigned");

const count = (n: number, word: string) => `${n} ${word}${n === 1 ? "" : "s"}`;

export const daysText = (days: number) => `${count(days, "day")} in status`;

export const waitingText = (days: number) => (days === 0 ? "Today" : count(days, "day"));

/** The open quotes and jobs beyond the one that sets the status, such as "+1 quote". */
export const otherWork = ({
  otherQuotes,
  otherJobs,
}: Pick<RequestSummary, "otherQuotes" | "otherJobs">) =>
  [
    otherQuotes ? `+${count(otherQuotes, "quote")}` : "",
    otherJobs ? `+${count(otherJobs, "job")}` : "",
  ]
    .filter(Boolean)
    .join(", ");
