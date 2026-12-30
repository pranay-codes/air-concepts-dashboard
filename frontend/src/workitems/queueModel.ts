/**
 * One row shape for every My Work source, so they can be merged, ranked and counted together.
 * Urgency comes only from facts the sources already hold; no new statuses are stored or implied.
 */
import { activityLabel } from "../scheduling/jobTypes";
import { dateLabel, localInput } from "../scheduling/calendarModel";
import type { PreparationTask, ScheduleEntry } from "../scheduling/contracts";
import { draftQuoteState } from "../scheduling/usePreparationWork";
import type { RecordLink, RequestAction, RequestSummary } from "../servicerequests/contracts";
import { actionLabels as requestActions, daysText, flagLabels } from "../servicerequests/text";
import { formatDate, formatFetchTime } from "../ui/format";
import { reviewReasonLabel, vworkStatusLabels, type VworkJob } from "../vworkjobs/contracts";
import type { WorkItem } from "./contracts";
import { isPastFollowUp, type WorkRow } from "./myWorkModel";
import { attentionLabel, flagLabel, stageLabels } from "./stageText";

export type QueueCategory = "appointments" | "requests" | "preparation" | "invoicing" | "quotes";
export type QueueView = "ALL" | "ACTION" | "TODAY" | "OVERDUE" | "BLOCKED" | "LATER";
export type Badge = { label: string; tone: "error" | "warning" | "information" | "neutral" };
export type Target =
  | { type: "request" | "schedule"; entityId: string; id: string }
  | { type: "vworkjob"; entityId: string; id: string }
  | { type: "quote"; item: WorkItem };

export type QueueRow = {
  key: string;
  category: QueueCategory;
  entityId: string;
  entityName: string;
  /** What the user has to do. */
  title: string;
  customer: string;
  reference?: { label: string; target: Target };
  /** The service request the record belongs to, when the row is not the request itself. */
  request?: { id: string; label: string };
  related: { label: string; href: string }[];
  details: string[];
  when: { label: string; value: string };
  /** ISO instant or date; older sorts first within the same urgency. */
  sortDate: string;
  badges: Badge[];
  problems: string[];
  action: { label: string; ariaLabel: string; id?: string; target: Target };
  overdue: boolean;
  blocked: boolean;
  today: boolean;
  upcoming: boolean;
  waiting: boolean;
};

/** Lower is more urgent: blocked, overdue, today, to do, upcoming, then waiting on others. */
export function urgency(row: QueueRow): number {
  if (row.blocked) return 0;
  if (row.overdue) return 1;
  if (row.waiting) return 5;
  if (row.today) return 2;
  return row.upcoming ? 4 : 3;
}

export const byUrgency = (a: QueueRow, b: QueueRow) =>
  urgency(a) - urgency(b) || a.sortDate.localeCompare(b.sortDate);

export function inView(row: QueueRow, view: QueueView): boolean {
  const later = (row.waiting || row.upcoming) && !row.blocked && !row.overdue && !row.today;
  switch (view) {
    case "ACTION":
      return !later && !(row.waiting && !row.blocked && !row.overdue);
    case "TODAY":
      return row.category === "appointments" && row.today;
    case "OVERDUE":
      return row.overdue;
    case "BLOCKED":
      return row.blocked;
    case "LATER":
      return later || (row.waiting && !row.blocked && !row.overdue);
    default:
      return true;
  }
}

const customer = (name: string | undefined | null) => name || "Customer not recorded";
const stamp = (instant: string) => {
  const local = localInput(instant);
  return `${dateLabel(local.slice(0, 10))} ${local.slice(11, 16)}`;
};
const base = { related: [], details: [], badges: [], problems: [] };
const calm = { overdue: false, blocked: false, today: false, upcoming: false, waiting: false };

const requestProblems: Partial<Record<RequestSummary["flags"][number], string>> = {
  INVOICE_NEEDS_REVIEW: "An invoice on this request needs review. Open the request and check it.",
  VWORK_JOB_CANCELLED:
    "A vWork job on this request was cancelled. Check it in vWork before continuing.",
};

export function requestRow(item: RequestSummary): QueueRow {
  const target: Target = { type: "request", entityId: item.entityId, id: item.id };
  const overdue = item.flags.includes("OVERDUE");
  const problems = item.flags.flatMap((flag) => requestProblems[flag] ?? []);
  const waiting = item.nextAction === "AWAIT_PAYMENT";
  return {
    ...base,
    ...calm,
    key: `request:${item.id}`,
    category: "requests",
    entityId: item.entityId,
    entityName: item.entityName,
    title: requestActions[item.nextAction] ?? "Review the request",
    customer: customer(item.customerName),
    reference: { label: item.reference, target },
    when: {
      label: "In status",
      value: typeof item.daysInStatus === "number" ? daysText(item.daysInStatus) : "Not recorded",
    },
    sortDate: item.statusEnteredAt ?? "",
    badges: item.flags.map((flag) => ({
      label: flagLabels[flag] ?? flag,
      tone: flag === "OVERDUE" ? "error" : "warning",
    })),
    problems,
    action: {
      label: "Open request",
      ariaLabel: `Open request ${item.reference} · ${item.customerName}`,
      target,
    },
    overdue,
    blocked: problems.length > 0,
    waiting,
  };
}

export function appointmentRow(entry: ScheduleEntry, now: Date = new Date()): QueueRow {
  const today = localInput(now.toISOString()).slice(0, 10);
  const startDay = localInput(entry.startsAt).slice(0, 10);
  const endDay = localInput(entry.endsAt).slice(0, 10);
  const visit = entry.kind === "QUOTING";
  const overdue = Date.parse(entry.endsAt) < now.getTime();
  const isToday = startDay <= today && today <= endDay;
  const upcoming = startDay > today;
  const target: Target = { type: "schedule", entityId: entry.entityId, id: entry.id };
  const badges: Badge[] = [];
  if (overdue) badges.push({ label: "Overdue", tone: "error" });
  if (isToday) badges.push({ label: "Today", tone: "warning" });
  if (upcoming) badges.push({ label: "Upcoming", tone: "neutral" });
  const label = visit ? "Open visit" : "Open work period";
  return {
    ...base,
    ...calm,
    key: `appointment:${entry.id}`,
    category: "appointments",
    entityId: entry.entityId,
    entityName: entry.entityName,
    title: visit
      ? upcoming
        ? "Attend the quoting visit"
        : "Complete the quoting visit"
      : overdue
        ? "Check the work period"
        : "Carry out the work period",
    customer: customer(entry.customerName),
    request:
      entry.serviceRequestId && entry.serviceRequestReference
        ? { id: entry.serviceRequestId, label: entry.serviceRequestReference }
        : undefined,
    details: [visit || entry.jobType ? activityLabel(entry) : "Work period"],
    when: { label: "Starts", value: stamp(entry.startsAt) },
    sortDate: entry.startsAt,
    badges,
    problems: overdue
      ? [
          visit
            ? "The visit time has passed and it is not completed. Complete, move or cancel it."
            : "The planned time has passed and the vWork job is not completed. Complete the job in vWork or move the work period.",
        ]
      : [],
    action: { label, ariaLabel: `${label} · ${entry.customerName}`, target },
    overdue,
    today: isToday,
    upcoming,
  };
}

export function preparationRow(task: PreparationTask): QueueRow {
  const state = draftQuoteState(task);
  const target: Target = { type: "schedule", entityId: task.entityId, id: task.entryId };
  const badges: Badge[] =
    state.kind === "blocked"
      ? [{ label: "Blocked", tone: "error" }]
      : state.kind === "waiting"
        ? [{ label: "Waiting on Xero", tone: "neutral" }]
        : [{ label: "To do", tone: "information" }];
  return {
    ...base,
    ...calm,
    key: `preparation:${task.entryId}`,
    category: "preparation",
    entityId: task.entityId,
    entityName: task.entityName,
    title: task.draftQuoteStatus === "CONFIRMED" ? "Link the draft quote" : "Prepare the quote",
    customer: customer(task.customerName),
    request:
      task.serviceRequestId && task.requestReference
        ? { id: task.serviceRequestId, label: task.requestReference }
        : undefined,
    when: { label: "Visited", value: dateLabel(localInput(task.startsAt).slice(0, 10)) },
    sortDate: task.startsAt,
    badges,
    problems: state.message ? [state.message] : [],
    action: {
      label: "Prepare quote",
      ariaLabel: `Prepare quote · ${task.customerName}`,
      target,
    },
    blocked: state.kind === "blocked",
    waiting: state.kind === "waiting",
  };
}

const invoicing: Record<string, { title: string; label: string }> = {
  READY_TO_INVOICE: { title: "Create the invoice", label: "Create invoice" },
  REVIEW_AND_SEND: { title: "Review and send the invoice", label: "Review and send" },
  REVIEW_INVOICE_MATCH: { title: "Review the invoice match", label: "Review match" },
};

export function invoicingRow(job: VworkJob, link?: RecordLink): QueueRow {
  const next = invoicing[job.nextAction ?? ""] ?? { title: "Review the job", label: "Review" };
  const name = job.reference || `vWork job ${job.id}`;
  const target: Target = { type: "vworkjob", entityId: job.entityId, id: job.id };
  const note = reviewReasonLabel(job.reviewReason);
  const blocked = job.nextAction === "REVIEW_INVOICE_MATCH" || !!note;
  const related: QueueRow["related"] = [];
  if (job.invoice?.url)
    related.push({ label: `Xero invoice ${job.invoice.number ?? ""}`, href: job.invoice.url });
  if (job.quote?.url)
    related.push({ label: `Xero quote ${job.quote.quoteNumber}`, href: job.quote.url });
  if (job.vworkUrl) related.push({ label: "vWork job", href: job.vworkUrl });
  return {
    ...base,
    ...calm,
    key: `invoicing:${job.entityId}:${job.id}`,
    category: "invoicing",
    entityId: job.entityId,
    entityName: job.entityName,
    title: next.title,
    customer: customer(job.customerName),
    reference: { label: name, target },
    request:
      link?.requestId && link.reference ? { id: link.requestId, label: link.reference } : undefined,
    related,
    details: [
      `vWork: ${vworkStatusLabels[job.vworkStatus] ?? job.vworkStatus}`,
      `Assigned to ${job.owner?.displayName ?? "no one"}`,
    ],
    when: {
      label: "Completed",
      value: job.completedAt ? formatFetchTime(job.completedAt) : "Not recorded",
    },
    sortDate: job.completedAt ?? "",
    badges: [
      blocked ? { label: "Blocked", tone: "error" } : { label: "To do", tone: "information" },
    ],
    problems: note ? [note] : [],
    action: {
      label: next.label,
      ariaLabel: `${next.label} ${name}`,
      id: `mywork-vwork-${job.entityId}-${job.id}`,
      target,
    },
    blocked,
  };
}

/** GL-VJ-08: quote work has two actions; anything else is a review. */
const quoteActions: Record<string, { title: string; label: string }> = {
  FOLLOW_UP: { title: "Follow up the quote", label: "Follow Up Quote" },
  CREATE_JOB: { title: "Create the vWork job", label: "Create vWork Job" },
  RESOLVE: { title: "Resolve the quote issue", label: "Resolve" },
};

export function quoteRow({ item, category }: WorkRow, today: string, link?: RecordLink): QueueRow {
  const next = quoteActions[item.nextAction ?? ""] ?? {
    title: category === "WAITING" ? "Waiting on others" : "Review the quote",
    label: "Review",
  };
  const target: Target = { type: "quote", item };
  const pastDue = isPastFollowUp(item, today);
  const notes = item.attention.map((code) => attentionLabel(code, item.stage));
  const badges: Badge[] = [
    category === "ATTENTION"
      ? { label: "Needs attention", tone: "warning" }
      : category === "ACTION"
        ? { label: "Your action", tone: "information" }
        : { label: "Waiting on others", tone: "neutral" },
  ];
  if (item.late) badges.push({ label: "Late", tone: "error" });
  if (pastDue) badges.push({ label: "Past due", tone: "error" });
  if (item.followUpDate === today) badges.push({ label: "Due today", tone: "warning" });
  if (!item.serviceRequestId) badges.push({ label: "No service request linked", tone: "warning" });
  for (const flag of item.flags)
    if (flag !== "LATE" && flag !== "JOB_ID_MISSING")
      badges.push({ label: flagLabel(flag), tone: "warning" });
  const requestId = item.serviceRequestId ?? link?.requestId;
  return {
    ...base,
    ...calm,
    key: `quote:${item.id}`,
    category: "quotes",
    entityId: item.entityId,
    entityName: item.entityName,
    title: next.title,
    customer: customer(item.customerName),
    reference: { label: item.quoteNumber, target },
    request: requestId && link?.reference ? { id: requestId, label: link.reference } : undefined,
    details: [
      item.jobId || "Job ID not recorded",
      stageLabels[item.stage],
      `${item.daysInStage} ${item.daysInStage === 1 ? "day" : "days"} in stage`,
      `Owner: ${item.owner?.displayName ?? "Unassigned"}`,
    ],
    when: {
      label: "Follow-up",
      value: item.followUpDate ? formatDate(item.followUpDate) : "No follow-up set",
    },
    sortDate: item.followUpDate || item.stageEnteredAt,
    badges,
    problems: notes.length
      ? [`${notes[0]}${notes.length > 1 ? ` (+${notes.length - 1} more in the job)` : ""}`]
      : [],
    action: {
      label: next.label,
      ariaLabel: `${next.label} ${item.quoteNumber}`,
      id: `mywork-action-${item.id}`,
      target,
    },
    overdue: item.late || pastDue,
    blocked: category === "ATTENTION",
    waiting: category === "WAITING",
  };
}

/** Whether a row is the same step on the same record as the request's next action. */
function sameStep(
  request: RequestSummary,
  row: QueueRow,
  source: Sources,
  requestsByRecord: Map<string, string>,
): boolean {
  if (row.entityId !== request.entityId) return false;
  const action: RequestAction = request.nextAction;
  const id = row.key.slice(row.key.lastIndexOf(":") + 1);
  const linked = row.request?.id === request.id;
  switch (row.category) {
    case "appointments":
      return (
        linked &&
        action ===
          (source.appointments.find((entry) => entry.id === id)?.kind === "QUOTING"
            ? "COMPLETE_VISIT"
            : "COMPLETE_JOB")
      );
    case "preparation":
      return linked && action === "PREPARE_QUOTE";
    case "quotes": {
      const next = source.quotes.find((quote) => quote.item.id === id)?.item.nextAction;
      return (
        linked &&
        ((action === "FOLLOW_UP_QUOTE" && next === "FOLLOW_UP") ||
          (action === "CREATE_JOB" && next === "CREATE_JOB"))
      );
    }
    case "invoicing": {
      const next = source.jobs.find((job) => job.id === id)?.nextAction;
      return (
        requestsByRecord.get(`JOB:${id}`) === request.id &&
        ((action === "CREATE_INVOICE" && next === "READY_TO_INVOICE") ||
          (action === "REVIEW_INVOICE" && next === "REVIEW_INVOICE_MATCH") ||
          (action === "SEND_INVOICE" && next === "REVIEW_AND_SEND"))
      );
    }
    default:
      return false;
  }
}

export type Sources = {
  requests: RequestSummary[];
  links: RecordLink[];
  appointments: ScheduleEntry[];
  preparation: PreparationTask[];
  jobs: VworkJob[];
  quotes: WorkRow[];
  today: string;
  now?: Date;
};

/**
 * Builds the queue. A request whose next action is already another row (the same step on the same record) is folded
 * into that row, keeping its reference and urgency. Every other item stays, so nothing outstanding is hidden.
 */
export function buildQueue(source: Sources): QueueRow[] {
  const quoteLinks = new Map(
    source.links.filter((l) => l.type === "QUOTE").map((l) => [l.recordId, l]),
  );
  const jobLinks = new Map(
    source.links.filter((l) => l.type === "JOB").map((l) => [l.externalId, l]),
  );
  const requestsByRecord = new Map(
    source.links.flatMap((l) =>
      l.requestId
        ? [[`${l.type}:${l.type === "JOB" ? l.externalId : l.recordId}`, l.requestId] as const]
        : [],
    ),
  );
  const rows = [
    ...source.appointments.map((entry) => appointmentRow(entry, source.now)),
    ...source.preparation.map(preparationRow),
    ...source.jobs.map((job) => invoicingRow(job, jobLinks.get(job.id))),
    ...source.quotes.map((row) => quoteRow(row, source.today, quoteLinks.get(row.item.id))),
  ].sort(byUrgency);
  for (const request of source.requests) {
    const own = requestRow(request);
    const match = rows.find((row) => sameStep(request, row, source, requestsByRecord));
    if (!match) {
      rows.push(own);
      continue;
    }
    rows[rows.indexOf(match)] = {
      ...match,
      request: { id: request.id, label: request.reference },
      badges: [
        ...match.badges,
        ...own.badges.filter((badge) => !match.badges.some((b) => b.label === badge.label)),
      ],
      problems: [...match.problems, ...own.problems],
      overdue: match.overdue || own.overdue,
      blocked: match.blocked || own.blocked,
      // The request says this step is the user's to do now.
      waiting: match.waiting && match.category !== "quotes",
    };
  }
  return rows;
}
