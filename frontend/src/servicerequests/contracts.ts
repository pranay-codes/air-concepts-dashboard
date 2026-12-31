import type { QuotePreparation } from "../quotes/SavedQuoteDetails";
import { isRecord } from "../api/client";
import type { components } from "../api/generated/schema";

type Schema = components["schemas"];
export type RequestStatus = NonNullable<Schema["ServiceRequestSummary"]["status"]>;
export type RequestAction = NonNullable<Schema["ServiceRequestSummary"]["nextAction"]>;
export type RequestFlag = NonNullable<Schema["ServiceRequestSummary"]["flags"]>[number];
export type CloseReason = NonNullable<Schema["ServiceRequestClose"]["reason"]>;
export type RequestSource = NonNullable<Schema["ServiceRequestDraft"]["source"]>;
export type RecordType = NonNullable<Schema["ServiceRequestLinkAction"]["type"]>;
export type RequestFilter =
  "OPEN" | "NEEDS_ME" | "UNASSIGNED" | "OVERDUE" | "CLOSED" | "ALL" | "UNSCHEDULED";
export type RequestSort = "WAITING" | "CUSTOMER" | "REFERENCE";
export type SortDirection = "ASC" | "DESC";
export type TaskKind = "REQUEST" | "QUOTE_FOLLOW_UP" | "JOB" | "INVOICE";

export type Person = { id: string; name: string; active: boolean };
export type RequestSummary = {
  id: string;
  entityId: string;
  entityName: string;
  reference: string;
  customerName: string;
  siteAddress: string;
  issueDescription: string;
  status: RequestStatus;
  nextAction: RequestAction;
  owner: Person | null;
  actionOwner: Person | null;
  flags: RequestFlag[];
  otherQuotes: number;
  otherJobs: number;
  statusEnteredAt: string;
  daysInStatus: number;
  createdAt: string;
  version: number;
};
export type RequestCounts = { open: number; needsMe: number; unassigned: number; overdue: number };
export type RequestPage = {
  items: RequestSummary[];
  page: number;
  more: boolean;
  counts: RequestCounts;
};
export type ContactFields = { name: string; email: string; phone: string; mobile: string };
export type RequestDraft = {
  entityId: string;
  customerName: string;
  /** Only the text of a request recorded before the fields below; the server rebuilds it from them. */
  contactDetails: string;
  contactFields: ContactFields;
  siteAddress: string;
  issueDescription: string;
  notes: string;
  source: RequestSource;
  equipmentNote: string;
  preferredDate: string | null;
  ownerId: string | null;
  xeroContactId: string | null;
  version: number;
};
export type Appointment = {
  id: string;
  kind: string;
  status: string;
  startsAt: string;
  endsAt: string;
  responsible: Person | null;
  employeeNames: string[];
  outcome: string | null;
  findings: string | null;
  chargeable: boolean;
  quoteItemId: string | null;
  jobId: string | null;
  syncStatus: string | null;
  syncError?: string | null;
  /** FR-01: the job type, and the booking whose vWork job may still be missing. */
  jobType?: string | null;
  bookingId?: string | null;
  bookingStatus?: string | null;
  /** BUG-02: the draft invoice of a chargeable visit; absent without Invoices access. */
  invoice?: VisitInvoice | null;
};
export type VisitInvoice = {
  state: string;
  errorCode?: string | null;
  invoiceId?: string | null;
  invoiceNumber?: string | null;
  invoiceStatus?: string | null;
  invoiceUrl?: string | null;
};
/** FR-01: a breakdown or maintenance booking that vWork has no job for yet. */
export const awaitingVworkJob = (a: Appointment) =>
  !!a.bookingId && !a.jobId && a.status !== "CANCELLED";
export type LinkedQuote = {
  vworkJobIssue?: string | null;
  id: string;
  quoteNumber: string;
  xeroStatus: string | null;
  stage: string;
  expiryDate: string | null;
  expired: boolean;
  followUpDate: string | null;
  owner: Person | null;
  total: string | null;
  currency: string | null;
  xeroUrl: string | null;
  description?: string | null;
  removed?: boolean;
  archived?: boolean;
};
export type LinkedJob = {
  id: string;
  vworkJobId: string;
  reference: string | null;
  vworkStatus: string | null;
  invoicingStatus: string | null;
  scheduled: boolean;
  workerName: string | null;
  invoiceNumber: string | null;
  invoiceStatus: string | null;
  /** Given only to a Director or Financial Admin (DEF-011). */
  invoiceUrl: string | null;
  /** The entity's own Xero invoice, so the invoice page can open; null when there is none to open. */
  invoiceId?: string | null;
};
export type RequestContact = { id: string; name: string | null; xeroUrl: string | null };
export type HistoryItem = {
  id: string;
  reference: string;
  issueDescription: string;
  status: RequestStatus;
  createdAt: string;
};
export type RequestCapabilities = {
  edit: boolean;
  link: boolean;
  unlink: boolean;
  close: boolean;
  reopen: boolean;
  createContact: boolean;
  delete: boolean;
};
export type RequestDeletion = {
  reference: string;
  version: number;
  deletable: boolean;
  blockers: string[];
};
export type RequestDetail = {
  summary: RequestSummary;
  contactDetails: string;
  contactFields: ContactFields;
  notes: string;
  source: RequestSource;
  equipmentNote: string;
  preferredDate: string | null;
  contact: RequestContact | null;
  closeReason: CloseReason | null;
  closingNote: string | null;
  closedAt: string | null;
  appointments: Appointment[];
  quotes: LinkedQuote[];
  jobs: LinkedJob[];
  customerHistory: HistoryItem[];
  capabilities: RequestCapabilities;
  /** Absent for people without access to quotes. */
  draftQuote?: DraftQuoteState | null;
  /** QP-03: one entry for each visit that needs a quote. */
  quotePreparations?: QuotePreparation[];
};
export type DraftQuoteState = {
  canCreate: boolean;
  blockedReason: string | null;
  progress: "NONE" | "IN_PROGRESS" | "FAILED" | "UNCONFIRMED";
  errorCode: string | null;
  confirmationRequired: boolean;
  defaultExpiryDate: string;
  /** GST percentage for the on-screen estimate. Xero calculates the real tax. */
  salesTaxRate?: number;
  /** DEF-097: the template chosen on the request's latest quoting visit. */
  suggestedVworkTemplateRef?: string | null;
  /** DEF-097: what the automatic vWork job will lack from the request. */
  jobReadiness?: ("SITE_ADDRESS" | "PHONE")[];
};
export type DraftQuoteCreate = {
  operationId: string;
  version: number;
  expiryDate: string;
  lines: { description: string; quantity: number; unitAmount: number }[];
  confirmNoQuoteInXero: boolean;
  preparationEntryIds?: string[];
  vworkTemplateRef?: string;
};
export type TimelineEntry = {
  at: string;
  recordType: string;
  eventType: string;
  actorName: string | null;
  recordLabel: string | null;
};
export type Timeline = { items: TimelineEntry[]; truncated: boolean };
export type Duplicate = {
  id: string;
  reference: string;
  customerName: string;
  siteAddress: string;
  status: RequestStatus;
};
export type RecordChoice = {
  id: string;
  label: string;
  customerName: string | null;
  detail: string | null;
};
export type RecordChoices = { items: RecordChoice[]; more: boolean };
export type RecordLink = {
  recordId: string;
  externalId: string;
  type: RecordType;
  requestId: string | null;
  reference: string | null;
  customerName: string | null;
  canLink: boolean;
};
export type RequestMyWork = { items: RequestSummary[]; links: RecordLink[]; truncated: boolean };
export type RequestSettings = {
  entityId: string;
  overdueWorkingDays: number;
  xeroShortCode: string | null;
  canCreate: boolean;
  canManage: boolean;
  staff: Person[];
  serviceManagerId: string | null;
  quoteExpiryDays: number;
};
export type ContactResult = {
  outcome: "CREATED" | "LINKED_EXISTING" | "MATCHES_FOUND" | "UNAVAILABLE";
  matches: { id: string; name: string }[];
  contactId: string | null;
};
export type WorkloadTask = {
  kind: TaskKind;
  id: string;
  entityId: string;
  entityName: string;
  label: string;
  customerName: string | null;
  action: string;
  ageDays: number;
  overdue: boolean;
  requestId: string | null;
  requestReference: string | null;
  externalId: string | null;
};
export type PersonWorkload = {
  person: Person | null;
  requests: number;
  quotes: number;
  jobs: number;
  invoices: number;
  overdue: number;
  tasks: WorkloadTask[];
};
export type Workload = {
  generatedAt: string;
  byStatus: { status: RequestStatus; count: number }[];
  open: number;
  unassigned: number;
  overdue: number;
  people: PersonWorkload[];
  truncated: boolean;
};

const strings = (...values: unknown[]) => values.every((value) => typeof value === "string");
const list = (value: unknown, item: (entry: Record<string, unknown>) => boolean) =>
  Array.isArray(value) && value.every((entry: unknown) => isRecord(entry) && item(entry));

export const isSummary = (v: unknown): v is RequestSummary =>
  isRecord(v) &&
  strings(v.id, v.entityId, v.reference, v.customerName, v.status, v.nextAction) &&
  Array.isArray(v.flags) &&
  typeof v.version === "number";
export const isPage = (v: unknown): v is RequestPage =>
  isRecord(v) &&
  Array.isArray(v.items) &&
  v.items.every(isSummary) &&
  typeof v.more === "boolean" &&
  isRecord(v.counts);
export const isDetail = (v: unknown): v is RequestDetail =>
  isRecord(v) &&
  isSummary(v.summary) &&
  isRecord(v.contactFields) &&
  list(v.appointments, (a) => strings(a.id, a.kind, a.status, a.startsAt)) &&
  list(v.quotes, (q) => strings(q.id, q.quoteNumber)) &&
  list(v.jobs, (j) => strings(j.id, j.vworkJobId)) &&
  list(v.customerHistory, (h) => strings(h.id, h.reference)) &&
  isRecord(v.capabilities);
export const isPreparation = (v: unknown): v is QuotePreparation =>
  isRecord(v) &&
  strings(v.entryId, v.visitStartsAt) &&
  typeof v.version === "number" &&
  list(v.lines, (line) => strings(line.description));
export const isDeletion = (v: unknown): v is RequestDeletion =>
  isRecord(v) &&
  strings(v.reference) &&
  typeof v.version === "number" &&
  typeof v.deletable === "boolean" &&
  Array.isArray(v.blockers) &&
  strings(...(v.blockers as unknown[]));
export const isTimeline = (v: unknown): v is Timeline =>
  isRecord(v) && list(v.items, (e) => strings(e.at, e.recordType, e.eventType));
export const isAddresses = (v: unknown): v is string[] =>
  Array.isArray(v) && v.every((address) => typeof address === "string");
export const isDuplicates = (v: unknown): v is Duplicate[] =>
  list(v, (d) => strings(d.id, d.reference, d.status));
export const isRecordChoices = (v: unknown): v is RecordChoices =>
  isRecord(v) && list(v.items, (c) => strings(c.id, c.label)) && typeof v.more === "boolean";
export const isRecordLink = (v: unknown): v is RecordLink =>
  isRecord(v) && strings(v.recordId, v.type) && typeof v.canLink === "boolean";
export const isMyWork = (v: unknown): v is RequestMyWork =>
  isRecord(v) &&
  Array.isArray(v.items) &&
  v.items.every(isSummary) &&
  list(v.links, (l) => strings(l.recordId, l.type));
export const isSettings = (v: unknown): v is RequestSettings =>
  isRecord(v) &&
  strings(v.entityId) &&
  typeof v.overdueWorkingDays === "number" &&
  typeof v.canCreate === "boolean" &&
  list(v.staff, (p) => strings(p.id, p.name));
export const isContactResult = (v: unknown): v is ContactResult =>
  isRecord(v) && strings(v.outcome) && list(v.matches, (m) => strings(m.id, m.name));
export const isWorkload = (v: unknown): v is Workload =>
  isRecord(v) &&
  typeof v.open === "number" &&
  list(v.byStatus, (s) => strings(s.status) && typeof s.count === "number") &&
  list(v.people, (p) => list(p.tasks, (t) => strings(t.kind, t.id, t.entityId, t.label)));
