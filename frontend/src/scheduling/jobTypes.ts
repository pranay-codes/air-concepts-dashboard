import type { ScheduleEntry } from "./contracts";

/** FR-01: what a schedule entry is for. OPERATIONAL is older job work whose type was never recorded. */
export type ActivityType =
  "QUOTING" | "BREAKDOWN" | "MAINTENANCE" | "SUPPLY_INSTALLATION" | "OPERATIONAL";

const labels: Record<string, string> = {
  QUOTING: "Quoting appointment",
  BREAKDOWN: "Breakdown",
  MAINTENANCE: "Maintenance",
  SUPPLY_INSTALLATION: "Supply and installation",
  OPERATIONAL: "Operational job",
};
/** The types a new entry can have, in the order they are offered. */
export const activityTypes: ActivityType[] = [
  "QUOTING",
  "BREAKDOWN",
  "MAINTENANCE",
  "SUPPLY_INSTALLATION",
];

type Typed = { kind: string; jobType?: string | null };
export const activityOf = (entry: Typed): ActivityType =>
  entry.kind === "QUOTING" ? "QUOTING" : ((entry.jobType as ActivityType) ?? "OPERATIONAL");
/** The one label for a schedule entry's type, wherever it is shown. */
export const activityLabel = (entry: Typed) => labels[activityOf(entry)] ?? labels["OPERATIONAL"]!;
export const typeLabel = (type: ActivityType) => labels[type]!;

/** Breakdown and maintenance work is booked from a service request without a quote. */
export const bookable = (type: string | null | undefined) =>
  type === "BREAKDOWN" || type === "MAINTENANCE";

export const matchesActivity = (entry: Typed, filter: string) =>
  !filter || entry.kind === filter || entry.jobType === filter;

/** Another day can join a job, or a booking still waiting for its job, until the work is finished or cancelled. */
export const canAddPeriod = (entry: ScheduleEntry) =>
  !!((entry.jobId && entry.externalJobId) || entry.bookingId) &&
  entry.status !== "CANCELLED" &&
  !["COMPLETED", "CANCELED"].includes(entry.jobStatus ?? "");

/** A booking without its vWork job: why, and what to do. Null once the job exists. */
export function bookingProblem(entry: ScheduleEntry): string | null {
  if (!entry.bookingId || entry.jobId || entry.status === "CANCELLED") return null;
  switch (entry.syncError) {
    case "VWORK_TEMPLATE_REQUIRED":
      return `No vWork template is chosen for ${activityLabel(entry).toLowerCase()} work. Ask a Director to choose one in Settings, then try again.`;
    case "VWORK_TEMPLATE_UNAVAILABLE":
      return "The chosen vWork template is no longer available in vWork. Ask a Director to choose another in Settings, then try again.";
    case "VWORK_GROUP_REQUIRED":
      return "This entity needs exactly one vWork group. Ask a Director to check its vWork groups in Settings, then try again.";
    case "VWORK_JOB_CREATION_UNAVAILABLE":
      return "vWork job creation is not switched on for this environment.";
    case "BOOKING_DETAILS_REQUIRED":
      return "The service request needs a physical site address, a phone number and a current Xero contact. Correct the request, then try again.";
    case "VWORK_CUSTOMER_MULTIPLE_MATCHES":
      return "vWork has more than one customer with this name. Merge or rename them in vWork, then try again.";
    case "VWORK_ASSET_DISABLED":
      return "This site is disabled in vWork. Enable it there, then try again.";
    case "XERO_CONTACT_UNAVAILABLE":
      return "The Xero contact could not be read. Check it in Xero, then try again.";
    case "VWORK_JOB_REJECTED":
      return "vWork did not accept the job. Check the customer and site details, then try again.";
    case "VWORK_JOB_UNVERIFIED":
      return "vWork has a job for this booking that could not be matched to this entity. Check the job in vWork, then try again.";
    case "VWORK_REFERENCE_IN_USE":
      return "Another job in vWork already uses this service request's number. Change that job's ID in vWork, then try again.";
    case "VWORK_OUTCOME_UNKNOWN":
      return "vWork did not confirm the job. Wait two minutes, then try again; vWork is checked first so a second job is not created.";
    case null:
    case undefined:
      return "The vWork job is being created.";
    default:
      return "vWork could not be reached. Try again; a second job will not be created.";
  }
}
