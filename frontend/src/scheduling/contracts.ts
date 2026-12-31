import type { LineValue, QuoteLineDraft } from "../quotes/lines";
import type { components } from "../api/generated/schema";
import { isRecord } from "../api/client";

export type ScheduleEntry = Omit<
  Required<components["schemas"]["ScheduleEntry"]>,
  | "jobId"
  | "externalJobId"
  | "responsibleId"
  | "quoteItemId"
  | "syncStatus"
  | "syncError"
  | "lastSyncedAt"
  | "externalRef"
  | "quoteNumber"
  | "xeroQuoteId"
  | "jobStatus"
  | "xeroContactId"
  | "xeroContactName"
  | "serviceRequestId"
  | "serviceRequestReference"
  | "outcome"
  | "findings"
  | "chargeable"
  | "vworkTemplateRef"
  | "jobReference"
  | "jobType"
  | "bookingId"
  | "bookingStatus"
> & {
  jobId: string | null;
  externalJobId: string | null;
  responsibleId: string | null;
  quoteItemId: string | null;
  syncStatus: string | null;
  syncError: string | null;
  lastSyncedAt: string | null;
  externalRef: string | null;
  quoteNumber: string | null;
  xeroQuoteId: string | null;
  jobStatus: string | null;
  xeroContactId: string | null;
  xeroContactName: string | null;
  serviceRequestId?: string | null;
  serviceRequestReference?: string | null;
  outcome?: string | null;
  findings?: string | null;
  chargeable?: boolean;
  vworkTemplateRef?: string | null;
  /** DEF-008: the job's vWork third-party ID, shown in place of its vWork ID when it has one. */
  jobReference?: string | null;
  /** FR-01: BREAKDOWN, MAINTENANCE or SUPPLY_INSTALLATION; null on quoting appointments and older job entries. */
  jobType?: string | null;
  /** FR-01: the booking shared by every day of one breakdown or maintenance job, and the state of its vWork job. */
  bookingId?: string | null;
  bookingStatus?: string | null;
};
/** DEF-008: what a person calls the job: its third-party ID, else its vWork job ID. */
export const jobLabel = (entry: ScheduleEntry) => entry.jobReference || entry.externalJobId;
export type ScheduleDraft = Omit<
  components["schemas"]["ScheduleDraft"],
  "jobId" | "responsibleId" | "acknowledgement" | "xeroContactId" | "serviceRequestId"
> & {
  jobId: string | null;
  responsibleId: string | null;
  acknowledgement: string | null;
  xeroContactId?: string | null;
  serviceRequestId?: string | null;
};
/** SR-FR-13..16: what a visit on a service request found. */
export type VisitAssessment = {
  outcome: string;
  findings: string;
  chargeable: boolean;
  /** DEF-005: with "Quote needed", the vWork job type the job is created from once the quote is accepted. */
  vworkTemplateRef?: string;
  /** QP-02: quote lines as typed on site. */
  quoteLines?: LineValue[];
};
/** What is sent when a visit is completed. */
export type VisitCompletion = Omit<VisitAssessment, "quoteLines"> & {
  quoteLines?: QuoteLineDraft[];
};
/** DEF-005: a vWork template assigned to the entity, offered as the job type. */
export type ScheduleVworkTemplate = { id: string; name: string; isDefault: boolean };
export const isVworkTemplates = (v: unknown): v is ScheduleVworkTemplate[] =>
  Array.isArray(v) &&
  v.every(
    (t) =>
      isRecord(t) &&
      typeof t.id === "string" &&
      typeof t.name === "string" &&
      typeof t.isDefault === "boolean",
  );
export type ScheduleContactOption = Required<components["schemas"]["ScheduleContactOption"]>;
export type ScheduleContactDetails = Required<components["schemas"]["ScheduleContactDetails"]>;
export const isContactOptions = (v: unknown): v is ScheduleContactOption[] =>
  Array.isArray(v) &&
  v.every((c) => isRecord(c) && typeof c.id === "string" && typeof c.name === "string");
export const isContactDetails = (v: unknown): v is ScheduleContactDetails =>
  isRecord(v) &&
  [v.id, v.entityId, v.name, v.contactDetails, v.streetAddress, v.postalAddress, v.fetchedAt].every(
    (x) => typeof x === "string",
  );
export type ScheduleEmployee = Required<components["schemas"]["ScheduleEmployee"]>;
export type ScheduleConflict = Required<components["schemas"]["ScheduleConflict"]>;
export type ScheduleCalendar = {
  entries: ScheduleEntry[];
  employees: ScheduleEmployee[];
  truncated: boolean;
  serviceManagerEntityIds?: string[];
};
type Choice = components["schemas"]["ScheduleChoice"];
export type ScheduleChoice = Required<Omit<Choice, "siteAddress" | "contactDetails">> & {
  siteAddress?: string | null;
  contactDetails?: string | null;
};
export type ScheduleChoices = { items: ScheduleChoice[]; page: number; more: boolean };
export type ScheduleSave = {
  saved: boolean;
  entry: ScheduleEntry | null;
  conflicts: ScheduleConflict[];
  acknowledgement: string | null;
};
export type PreparationTask = Required<components["schemas"]["PreparationTask"]>;
const strings = (v: unknown): v is string[] =>
  Array.isArray(v) && v.every((x) => typeof x === "string");
export const isEntry = (v: unknown): v is ScheduleEntry =>
  isRecord(v) &&
  [
    v.id,
    v.entityId,
    v.entityName,
    v.kind,
    v.customerName,
    v.description,
    v.startsAt,
    v.endsAt,
    v.status,
  ].every((x) => typeof x === "string") &&
  strings(v.employeeIds) &&
  typeof v.version === "number";
export const isCalendar = (v: unknown): v is ScheduleCalendar =>
  isRecord(v) &&
  Array.isArray(v.entries) &&
  v.entries.every(isEntry) &&
  Array.isArray(v.employees) &&
  v.employees.every(
    (e) =>
      isRecord(e) &&
      typeof e.id === "string" &&
      typeof e.name === "string" &&
      typeof e.active === "boolean",
  ) &&
  typeof v.truncated === "boolean";
export const isChoices = (v: unknown): v is ScheduleChoices =>
  isRecord(v) &&
  Array.isArray(v.items) &&
  v.items.every(
    (c) =>
      isRecord(c) &&
      typeof c.id === "string" &&
      typeof c.entityId === "string" &&
      typeof c.label === "string",
  ) &&
  typeof v.more === "boolean" &&
  typeof v.page === "number";
export const isSave = (v: unknown): v is ScheduleSave =>
  isRecord(v) &&
  typeof v.saved === "boolean" &&
  (!v.saved || isEntry(v.entry)) &&
  Array.isArray(v.conflicts) &&
  v.conflicts.every(
    (c) =>
      isRecord(c) &&
      typeof c.employeeId === "string" &&
      typeof c.startsAt === "string" &&
      typeof c.endsAt === "string",
  );
export const isTasks = (v: unknown): v is PreparationTask[] =>
  Array.isArray(v) &&
  v.every(
    (t) =>
      isRecord(t) &&
      [t.entryId, t.entityId, t.entityName, t.customerName, t.description, t.startsAt].every(
        (x) => typeof x === "string",
      ),
  );
export const isEntries = (v: unknown): v is ScheduleEntry[] => Array.isArray(v) && v.every(isEntry);
