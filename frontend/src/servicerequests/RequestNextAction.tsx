import { Button } from "../ui/Action";
import { useContext, useId, useState, type ReactNode } from "react";
import { InvoiceNavigationContext } from "../invoices/navigation";
import { formatFetchTime } from "../ui/format";
import { activityLabel } from "../scheduling/jobTypes";
import {
  awaitingVworkJob,
  type LinkedJob,
  type LinkedQuote,
  type RequestDetail,
} from "./contracts";
import { actionLabels } from "./text";

/** The pages and writes this user's module permissions allow, apart from the request itself. */
export type NextActionAccess = {
  openQuotes: boolean;
  openJobs: boolean;
  openSchedule: boolean;
  schedule: boolean;
};

export type NextActionHandlers = {
  onBook(): void;
  onDraftQuote(): void;
  /** Present while a visit's quote details can still be edited. */
  onQuoteDetails?(): void;
  onCloseRequest(): void;
  onOpenQuote(itemId: string, edit: boolean): void;
  onOpenVworkJob(vworkJobId: string): void;
  onOpenSchedule(entryId: string): void;
  onScheduleJob?(job: LinkedJob): void;
};

type Choice = { key: string; label: string; run(): void };
type Resolved = { choices: Choice[]; reason?: string };

const NO_EDIT = "You do not have access to change this request.";
const NO_QUOTES = "You do not have access to quotes.";
const NO_JOBS = "You do not have access to vWork jobs.";
const NO_SCHEDULE = "You do not have access to scheduling.";
const NOT_FOUND = "The linked record is not available. Sync or link it to this request.";

const unavailable = (reason: string): Resolved => ({ choices: [], reason });
const single = (key: string, run: () => void): Resolved => ({
  choices: [{ key, label: "", run }],
});
const found = (choices: Choice[]): Resolved =>
  choices.length ? { choices } : unavailable(NOT_FOUND);

const lost = (quote: LinkedQuote) =>
  quote.xeroStatus === "DECLINED" || quote.xeroStatus === "DELETED" || quote.expired;
const jobName = (job: LinkedJob) => `Job ${job.reference || job.vworkJobId}`;
const cancelled = (job: LinkedJob) => job.vworkStatus === "CANCELED";
const settled = (job: LinkedJob) => ["PAID", "VOIDED", "DELETED"].includes(job.invoiceStatus ?? "");
const started = (job: LinkedJob) =>
  job.scheduled || job.vworkStatus === "STARTED" || job.vworkStatus === "PAUSED";
const open = (job: LinkedJob) =>
  job.invoicingStatus === "NOT_COMPLETED" && job.vworkStatus !== "COMPLETED" && !cancelled(job);

/** Finds the records the server's next action refers to. It never decides what the action is. */
function resolve(
  detail: RequestDetail,
  readOnly: boolean,
  access: NextActionAccess,
  canEditQuotes: boolean,
  openInvoice: ((invoiceId: string) => void) | null,
  handlers: NextActionHandlers,
): Resolved {
  const quotes = detail.quotes.filter((quote) => !quote.removed);
  const quoteChoices = (matches: LinkedQuote[], edit: boolean): Resolved =>
    !access.openQuotes
      ? unavailable(NO_QUOTES)
      : found(
          matches.map((quote) => ({
            key: quote.id,
            label: `Quote ${quote.quoteNumber}`,
            run: () => handlers.onOpenQuote(quote.id, edit),
          })),
        );
  const jobChoices = (matches: LinkedJob[]): Resolved =>
    !access.openJobs
      ? unavailable(NO_JOBS)
      : found(
          matches.map((job) => ({
            key: job.id,
            label: jobName(job),
            run: () => handlers.onOpenVworkJob(job.vworkJobId),
          })),
        );
  /** The invoice page where it can be opened, otherwise the job that carries the invoice. */
  const invoiceChoices = (matches: LinkedJob[], visitStatuses: string[]): Resolved => {
    // BUG-02: a chargeable visit's own invoice belongs to no job.
    const visits = detail.appointments.flatMap((visit): Choice[] => {
      const invoiceId = visit.invoice?.invoiceId;
      return openInvoice && invoiceId && visitStatuses.includes(visit.invoice?.invoiceStatus ?? "")
        ? [
            {
              key: visit.id,
              label: `Invoice ${visit.invoice?.invoiceNumber ?? "draft"}`,
              run: () => openInvoice(invoiceId),
            },
          ]
        : [];
    });
    const jobs = matches.flatMap((job): Choice[] => {
      const label = job.invoiceNumber ? `Invoice ${job.invoiceNumber}` : jobName(job);
      const invoiceId = job.invoiceId;
      if (openInvoice && invoiceId)
        return [{ key: job.id, label, run: () => openInvoice(invoiceId) }];
      return access.openJobs
        ? [{ key: job.id, label, run: () => handlers.onOpenVworkJob(job.vworkJobId) }]
        : [];
    });
    const choices = [...jobs, ...visits];
    if (choices.length) return { choices };
    return unavailable(matches.length ? "You do not have access to this invoice." : NOT_FOUND);
  };

  switch (detail.summary.nextAction) {
    case "ARRANGE_ASSESSMENT":
    case "BOOK_VISIT":
      if (readOnly) return unavailable(NO_EDIT);
      return access.schedule ? single("book", handlers.onBook) : unavailable(NO_SCHEDULE);
    case "COMPLETE_VISIT":
      if (!access.openSchedule) return unavailable(NO_SCHEDULE);
      return found(
        detail.appointments
          .filter((visit) => visit.kind === "QUOTING" && visit.status === "SCHEDULED")
          .map((visit) => ({
            key: visit.id,
            label: `Visit ${formatFetchTime(visit.startsAt)}`,
            run: () => handlers.onOpenSchedule(visit.id),
          })),
      );
    case "PREPARE_QUOTE": {
      const drafts = quotes.filter((quote) => quote.xeroStatus === "DRAFT" && !quote.archived);
      if (drafts.length) return quoteChoices(drafts, canEditQuotes);
      if (readOnly) return unavailable(NO_EDIT);
      const state = detail.draftQuote;
      if (state?.canCreate && !state.blockedReason) return single("draft", handlers.onDraftQuote);
      if (handlers.onQuoteDetails) return single("details", handlers.onQuoteDetails);
      return unavailable(state?.blockedReason ?? "You do not have access to create quotes.");
    }
    case "FOLLOW_UP_QUOTE":
      return quoteChoices(
        quotes.filter(
          (quote) =>
            !lost(quote) &&
            quote.stage !== "CLOSED" &&
            !["DRAFT", "ACCEPTED", "INVOICED"].includes(quote.xeroStatus ?? ""),
        ),
        false,
      );
    case "DECIDE_QUOTE": {
      const dead = quotes.filter((quote) => lost(quote) || quote.stage === "CLOSED");
      return quoteChoices(dead.length ? dead : quotes, false);
    }
    // FR-01: a booking whose vWork job is missing; the appointment says why and offers the retry.
    case "CREATE_JOB":
      if (!access.openSchedule) return unavailable(NO_SCHEDULE);
      return found(
        detail.appointments.filter(awaitingVworkJob).map((day) => ({
          key: day.id,
          label: `${activityLabel(day)} ${formatFetchTime(day.startsAt)}`,
          run: () => handlers.onOpenSchedule(day.id),
        })),
      );
    case "SCHEDULE_JOB": {
      const jobs = detail.jobs.filter((job) => open(job) && !started(job));
      if (!jobs.length)
        return unavailable("The vWork job is not on this request yet. Sync to bring it in.");
      if (readOnly) return unavailable(NO_EDIT);
      if (!access.schedule) return unavailable(NO_SCHEDULE);
      const schedule = handlers.onScheduleJob;
      if (!schedule) return jobChoices(jobs);
      return {
        choices: jobs.map((job) => ({
          key: job.id,
          label: jobName(job),
          run: () => schedule(job),
        })),
      };
    }
    case "COMPLETE_JOB":
      return jobChoices(detail.jobs.filter((job) => open(job) && started(job)));
    case "CREATE_INVOICE":
      return jobChoices(
        detail.jobs.filter(
          (job) =>
            job.invoicingStatus === "READY_TO_INVOICE" ||
            (job.invoicingStatus === "NOT_COMPLETED" && job.vworkStatus === "COMPLETED"),
        ),
      );
    case "REVIEW_INVOICE":
      return jobChoices(
        detail.jobs.filter(
          (job) =>
            job.invoicingStatus === "NEEDS_REVIEW" ||
            job.invoiceStatus === "VOIDED" ||
            job.invoiceStatus === "DELETED",
        ),
      );
    case "SEND_INVOICE":
      return invoiceChoices(
        detail.jobs.filter((job) => job.invoicingStatus === "INVOICE_CREATED" && !settled(job)),
        ["DRAFT", "SUBMITTED"],
      );
    case "AWAIT_PAYMENT":
      return invoiceChoices(
        detail.jobs.filter((job) => job.invoicingStatus === "INVOICED" && !settled(job)),
        ["AUTHORISED"],
      );
    case "CONFIRM_CLOSE":
    case "CLOSE_REQUEST":
      return detail.capabilities.close
        ? single("close", handlers.onCloseRequest)
        : unavailable("A Director or Financial Admin closes this request.");
    default:
      return { choices: [] };
  }
}

export const NextActionLabel = ({ children }: { children: ReactNode }) => (
  <>
    {children} <span aria-hidden="true">→</span>
  </>
);

/** The request's next action as the way to carry it out (SR-NA-01). */
export function RequestNextAction({
  detail,
  readOnly,
  access,
  canEditQuotes,
  handlers,
}: {
  detail: RequestDetail;
  readOnly: boolean;
  access: NextActionAccess;
  canEditQuotes: boolean;
  handlers: NextActionHandlers;
}) {
  const listId = useId();
  const [choosing, setChoosing] = useState(false);
  const navigation = useContext(InvoiceNavigationContext);
  const { nextAction, entityId } = detail.summary;
  const label = actionLabels[nextAction];
  const { choices, reason } = resolve(
    detail,
    readOnly,
    access,
    canEditQuotes,
    navigation ? (invoiceId) => navigation.openInvoice(entityId, invoiceId) : null,
    handlers,
  );
  const [first] = choices;
  if (!first)
    return (
      <>
        {label}
        {reason ? <p className="supporting">{reason}</p> : null}
      </>
    );
  const several = choices.length > 1;
  return (
    <>
      <Button
        variant="primary"
        className="next-action"
        aria-expanded={several ? choosing : undefined}
        aria-controls={several ? listId : undefined}
        onClick={several ? () => setChoosing((value) => !value) : first.run}
      >
        <NextActionLabel>{label}</NextActionLabel>
      </Button>
      {several && choosing ? (
        <ul id={listId} className="next-action-choices" aria-label={`Choose for: ${label}`}>
          {choices.map((choice) => (
            <li key={choice.key}>
              <Button variant="text" onClick={choice.run}>
                {choice.label}
              </Button>
            </li>
          ))}
        </ul>
      ) : null}
    </>
  );
}
