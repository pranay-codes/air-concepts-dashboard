import { Button } from "../ui/Action";
import type { ReactNode } from "react";
import { Modal } from "../ui/Modal";
import type { ScheduleEntry, VisitAssessment } from "./contracts";
import { outcomeLabels } from "../servicerequests/text";
import { dateLabel, localInput, timeLabel } from "./calendarModel";

/** What completing a visit does, taken from the backend rules in ScheduleService.complete. */
export function completionEffect(
  entry: ScheduleEntry,
  assessment: VisitAssessment,
  quoteLinked?: boolean,
) {
  const quoteNeeded = entry.serviceRequestId ? assessment.outcome === "QUOTE_NEEDED" : true;
  const needsQuote = !!entry.serviceRequestId && assessment.outcome === "QUOTE_NEEDED";
  // A request that already has a quote does not get another one (QV-05).
  const draftQuote = needsQuote && !quoteLinked;
  return {
    status: quoteNeeded ? "Awaiting quote" : "Completed",
    draftQuote,
    message: draftQuote
      ? "Completing this visit will update its status and create a draft quote in Xero. The quote will not be sent to the customer."
      : needsQuote
        ? "Completing this visit will update its status. The existing Xero quote will not be replaced."
        : quoteNeeded
          ? "Completing this visit will move it to Awaiting quote and give its owner a task to link a quote. No quote is created in Xero."
          : assessment.outcome === "RESOLVED_ON_SITE" && assessment.chargeable
            ? "Completing this visit will update its status to Completed. If automatic draft invoices are on for this entity, one draft invoice is created in Xero. It is not approved or sent. No quote is created in Xero."
            : "Completing this visit will update its status to Completed. No quote is created in Xero.",
  };
}

/** A short decision dialog for a workflow action, with a safe way back. */
export function ScheduleActionDialog({
  title,
  confirmLabel,
  backLabel = "Go back",
  busyLabel,
  busy,
  disabled = false,
  destructive = false,
  children,
  onConfirm,
  onBack,
}: {
  title: string;
  confirmLabel: string;
  backLabel?: string;
  busyLabel: string;
  busy: boolean;
  disabled?: boolean;
  destructive?: boolean;
  children: ReactNode;
  onConfirm(): void;
  onBack(): void;
}) {
  return (
    <Modal
      title={title}
      className="schedule-confirm"
      onClose={() => {
        if (!busy) onBack();
      }}
    >
      <div className="schedule-confirm-body">{children}</div>
      <div className="schedule-confirm-actions">
        <Button variant="tertiary" data-autofocus onClick={onBack} disabled={busy}>
          {backLabel}
        </Button>
        <Button
          type="button"
          variant={destructive ? "destructive" : "primary"}
          aria-busy={busy}
          aria-disabled={busy || disabled}
          disabled={disabled || busy}
          onClick={() => {
            if (!busy && !disabled) onConfirm();
          }}
        >
          {busy ? busyLabel : confirmLabel}
        </Button>
      </div>
    </Modal>
  );
}

export function CompleteVisitDialog({
  entry,
  assessment,
  quoteLinked,
  problem,
  busy,
  onConfirm,
  onBack,
}: {
  entry: ScheduleEntry;
  assessment: VisitAssessment;
  quoteLinked?: boolean;
  /** What is still missing before the visit can be completed, or null. */
  problem: string | null;
  busy: boolean;
  onConfirm(): void;
  onBack(): void;
}) {
  const effect = completionEffect(entry, assessment, quoteLinked);
  const day = dateLabel(localInput(entry.startsAt).slice(0, 10));
  return (
    <ScheduleActionDialog
      title="Complete this visit?"
      confirmLabel="Confirm completion"
      busyLabel="Completing…"
      busy={busy}
      disabled={!!problem}
      onConfirm={onConfirm}
      onBack={onBack}
    >
      <dl className="schedule-confirm-details">
        <div>
          <dt>Visit</dt>
          <dd>
            {day}, {timeLabel(entry.startsAt)}–{timeLabel(entry.endsAt)}
            {entry.description ? ` · ${entry.description}` : ""}
          </dd>
        </div>
        <div>
          <dt>Customer</dt>
          <dd>{entry.customerName || "Not recorded"}</dd>
        </div>
        <div>
          <dt>Chargeable</dt>
          <dd>
            {entry.serviceRequestId ? (assessment.chargeable ? "Yes" : "No") : "Not recorded"}
          </dd>
        </div>
        {entry.serviceRequestId ? (
          <div>
            <dt>Outcome</dt>
            <dd>{outcomeLabels[assessment.outcome] ?? "Not chosen"}</dd>
          </div>
        ) : null}
        <div>
          <dt>Resulting status</dt>
          <dd>{effect.status}</dd>
        </div>
      </dl>
      {problem ? (
        <p role="alert" className="schedule-error">
          Required information is missing: {problem}
        </p>
      ) : null}
      <p>{effect.message}</p>
    </ScheduleActionDialog>
  );
}
