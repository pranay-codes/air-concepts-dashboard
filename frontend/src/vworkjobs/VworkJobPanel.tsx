import { useCallback, useEffect, useId, useState, type FormEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { Profile, StaffOption } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { formatFetchTime, formatMoney } from "../ui/format";
import { Modal } from "../ui/Modal";
import { InvoiceDialog } from "./InvoiceDialog";
import { LinkQuoteDialog } from "./LinkQuoteDialog";
import { LinkInvoiceDialog } from "./LinkInvoiceDialog";
import { MarkInvoicedDialog } from "./MarkInvoicedDialog";
import {
  invoicingLabels,
  nextActionLabels,
  noteStatusLabels,
  reviewReasonLabel,
  vworkStatusLabels,
  type InvoicingStatus,
  type VworkJob,
  type VworkJobDetail,
} from "./contracts";
import { useRefreshOnSync } from "../sync/syncRevision";

type Dialog =
  "quote-link" | "invoice" | "mark" | "link" | "unlink" | "no-invoice" | "recreate-sheet" | null;

function ReasonDialog({
  title,
  label,
  submit,
  busy,
  error,
  onSubmit,
  onClose,
  pattern,
  hint,
}: {
  title: string;
  label: string;
  submit: string;
  busy: boolean;
  error: unknown;
  onSubmit(value: string): void;
  onClose(): void;
  pattern?: RegExp;
  hint?: string;
}) {
  const id = useId();
  const [value, setValue] = useState("");
  const valid = value.trim() !== "" && (!pattern || pattern.test(value.trim()));
  function send(event: FormEvent) {
    event.preventDefault();
    if (valid && !busy) onSubmit(value.trim());
  }
  return (
    <Modal title={title} onClose={() => !busy && onClose()}>
      <form onSubmit={send}>
        <div className="field">
          <label htmlFor={`${id}-value`}>{label}</label>
          <input
            id={`${id}-value`}
            data-autofocus
            value={value}
            maxLength={500}
            aria-describedby={hint ? `${id}-hint` : undefined}
            onChange={(event) => setValue(event.target.value)}
          />
          {hint ? (
            <p id={`${id}-hint`} className="supporting">
              {hint}
            </p>
          ) : null}
        </div>
        {error ? <Failure error={error} /> : null}
        <div className="dialog-actions">
          <button type="submit" className="primary" disabled={!valid || busy}>
            {busy ? "Saving…" : submit}
          </button>
          <button type="button" disabled={busy} onClick={onClose}>
            Cancel
          </button>
        </div>
      </form>
    </Modal>
  );
}

/** GL-VJ-02..07: one vWork job — its vWork status, invoicing status, links, notes, history and the actions the role may take. */
export function VworkJobPanel({
  api,
  profile,
  entityId,
  jobId,
  owners,
  onBack,
  onChanged,
  onAccessDenied,
  onOpenInvoice,
  onOpenQuote,
}: {
  api: DashboardApi;
  profile: Profile;
  entityId: string;
  jobId: string;
  owners: StaffOption[];
  onBack(): void;
  onChanged(): void;
  onAccessDenied(): void;
  onOpenInvoice?(invoiceId: string): void;
  onOpenQuote?(workItemId: string): void;
}) {
  const canManage = profile.role === "DIRECTOR" || profile.role === "FINANCIAL_ADMIN";
  const scope = `${profile.subject}:${entityId}:${jobId}`;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.vworkJob(entityId, jobId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, jobId, onAccessDenied],
  );
  const resource = useResource(`vwork-job:${scope}`, load);
  useRefreshOnSync(resource.revalidate, entityId);
  const action = useAction(scope);
  // A local result stands only until the next server read, so the panel never shows an older copy.
  const [override, setOverride] = useState<{
    scope: string;
    base: Date | null;
    detail: VworkJobDetail;
  } | null>(null);
  const [dialog, setDialog] = useState<Dialog>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const detail =
    override?.scope === scope && override.base === resource.loadedAt
      ? override.detail
      : resource.data;

  const jobSheet = detail?.jobSheet;
  const jobSheetStatus = jobSheet?.status;
  const refreshJobSheet = resource.revalidate;
  useEffect(() => {
    if (jobSheetStatus !== "PENDING" && !jobSheet?.retryScheduled) return;
    const timer = window.setInterval(refreshJobSheet, 10_000);
    return () => window.clearInterval(timer);
  }, [jobSheetStatus, jobSheet?.retryScheduled, refreshJobSheet]);

  async function run(
    operation: (signal: AbortSignal) => Promise<VworkJobDetail>,
    message: string,
    after?: () => void,
  ) {
    const result = await action.run(operation, (error) => {
      if (isAccessFailure(error)) onAccessDenied();
    });
    if (result) {
      setOverride({ scope, base: resource.loadedAt, detail: result });
      setNotice(message);
      setDialog(null);
      onChanged();
      after?.();
    }
  }

  if (!detail)
    return (
      <section aria-labelledby="vwork-job-heading">
        <button type="button" onClick={onBack}>
          Back to vWork jobs
        </button>
        {resource.status === "error" ? (
          <Failure error={resource.error} onRetry={resource.refresh} label="Retry job" />
        ) : (
          <Loading label="Loading the job…" />
        )}
      </section>
    );

  const job: VworkJob = detail.job;
  const name = job.reference || `vWork job ${job.id}`;
  const reason = reviewReasonLabel(job.reviewReason);
  const status = job.invoicingStatus as InvoicingStatus;
  const completed = job.vworkStatus === "COMPLETED" && !job.deleted;
  const canCreate =
    canManage &&
    completed &&
    !job.invoice &&
    (status === "READY_TO_INVOICE" || status === "NEEDS_REVIEW");
  const canMark = canManage && completed && status !== "INVOICED" && status !== "NO_INVOICE_NEEDED";
  const canLink = canManage && completed && !job.invoice && status !== "NO_INVOICE_NEEDED";
  const busy = action.busy;

  return (
    <section aria-labelledby="vwork-job-heading">
      <button type="button" onClick={onBack}>
        Back to vWork jobs
      </button>
      <h1 id="vwork-job-heading">{name}</h1>
      <p className="supporting">
        {job.entityName} · {job.customerName || "Customer not recorded"}
        {job.historic ? " · Historic job" : ""}
      </p>
      {notice ? <Notice tone="success">{notice}</Notice> : null}
      {action.error ? <Failure error={action.error} /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry job" />
      ) : null}
      {reason ? <Notice>{reason}</Notice> : null}
      {dialog === "recreate-sheet" && job.invoice ? (
        <Modal title="Recreate job sheet?" onClose={() => !busy && setDialog(null)}>
          <p>This replaces the existing job sheet on the linked invoice in Xero.</p>
          <div className="dialog-actions">
            <button
              type="button"
              className="primary"
              disabled={busy}
              onClick={() =>
                void run(
                  (signal) =>
                    api.requestVworkJobSheet(
                      entityId,
                      job.id,
                      job.invoice!.xeroInvoiceId,
                      "RECREATE",
                      signal,
                    ),
                  "Job sheet queued.",
                )
              }
            >
              Replace job sheet
            </button>
            <button type="button" disabled={busy} onClick={() => setDialog(null)}>
              Cancel
            </button>
          </div>
        </Modal>
      ) : null}
      <div className="card">
        <h2>vWork</h2>
        <dl className="detail-metadata">
          <div>
            <dt>vWork status</dt>
            <dd>
              <span className="badge information">
                {vworkStatusLabels[job.vworkStatus] ?? job.vworkStatus}
              </span>
              {job.deleted ? " (deleted in vWork)" : ""}
            </dd>
          </div>
          <div>
            <dt>Scheduled</dt>
            <dd>{job.scheduledStart ? formatFetchTime(job.scheduledStart) : "Not scheduled"}</dd>
          </div>
          <div>
            <dt>Completed</dt>
            <dd>{job.completedAt ? formatFetchTime(job.completedAt) : "Not completed"}</dd>
          </div>
          <div>
            <dt>Worker</dt>
            <dd>{job.workerName || "Not recorded"}</dd>
          </div>
          <div>
            <dt>Last synced</dt>
            <dd>{formatFetchTime(new Date(job.syncedAt))}</dd>
          </div>
        </dl>
        {job.description ? <p>{job.description}</p> : null}
        <div className="stack-actions">
          {job.vworkUrl ? (
            <a href={job.vworkUrl} target="_blank" rel="noopener noreferrer">
              Open in vWork
            </a>
          ) : null}
        </div>
      </div>
      <div className="card">
        <h2>Invoicing</h2>
        <dl className="detail-metadata">
          <div>
            <dt>Invoicing status</dt>
            <dd>
              <span
                className={`badge ${status === "INVOICED" ? "success" : status === "NEEDS_REVIEW" ? "warning" : "information"}`}
              >
                {invoicingLabels[status] ?? status}
              </span>
            </dd>
          </div>
          <div>
            <dt>Required next action</dt>
            <dd>
              {job.nextAction ? (nextActionLabels[job.nextAction] ?? job.nextAction) : "None"}
            </dd>
          </div>
          <div>
            <dt>Assigned to</dt>
            <dd>
              {canManage ? (
                <select
                  aria-label={`Assigned user for ${name}`}
                  value={job.owner?.id ?? ""}
                  disabled={busy}
                  onChange={(event) =>
                    void run(
                      (signal) =>
                        api.assignVworkJob(
                          entityId,
                          job.id,
                          {
                            version: job.version,
                            ...(event.target.value ? { ownerId: event.target.value } : {}),
                          },
                          signal,
                        ),
                      "Assignment saved.",
                    )
                  }
                >
                  <option value="">Unassigned</option>
                  {job.owner && !owners.some((owner) => owner.id === job.owner?.id) ? (
                    <option value={job.owner.id}>{job.owner.displayName}</option>
                  ) : null}
                  {owners.map((owner) => (
                    <option key={owner.id} value={owner.id}>
                      {owner.displayName}
                    </option>
                  ))}
                </select>
              ) : (
                (job.owner?.displayName ?? "Unassigned")
              )}
            </dd>
          </div>
          <div>
            <dt>Linked quote</dt>
            <dd>
              {job.quote ? (
                <>
                  {onOpenQuote ? (
                    <button
                      type="button"
                      className="text-button"
                      onClick={() => onOpenQuote(job.quote!.workItemId)}
                    >
                      {job.quote.quoteNumber}
                    </button>
                  ) : (
                    job.quote.quoteNumber
                  )}{" "}
                  <span className="supporting">Xero quote status: {job.quote.xeroQuoteStatus}</span>
                  {job.quote.url ? (
                    <>
                      {" "}
                      <a href={job.quote.url} target="_blank" rel="noopener noreferrer">
                        Open in Xero
                      </a>
                    </>
                  ) : null}
                </>
              ) : (
                "No quote linked"
              )}
            </dd>
          </div>
          <div>
            <dt>Linked invoice</dt>
            <dd>
              {job.invoice ? (
                <>
                  {onOpenInvoice ? (
                    <button
                      type="button"
                      className="text-button"
                      onClick={() => onOpenInvoice(job.invoice!.xeroInvoiceId)}
                    >
                      {job.invoice.number || "Invoice"}
                    </button>
                  ) : (
                    (job.invoice.number ?? "Invoice")
                  )}{" "}
                  <span className="supporting">
                    {job.invoice.status ?? ""}
                    {job.invoice.total ? ` · ${formatMoney(job.invoice.total, undefined)}` : ""}
                  </span>
                  {job.invoice.url ? (
                    <>
                      {" "}
                      <a href={job.invoice.url} target="_blank" rel="noopener noreferrer">
                        Open in Xero
                      </a>
                    </>
                  ) : null}
                </>
              ) : (
                "No invoice linked"
              )}
              {canManage && job.invoice && (!jobSheet || jobSheetStatus === "ATTACHED") ? (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    if (jobSheet) setDialog("recreate-sheet");
                    else
                      void run(
                        (signal) =>
                          api.requestVworkJobSheet(
                            entityId,
                            job.id,
                            job.invoice!.xeroInvoiceId,
                            "CREATE",
                            signal,
                          ),
                        "Job sheet queued.",
                      );
                  }}
                >
                  {jobSheet ? "Recreate job sheet" : "Create job sheet"}
                </button>
              ) : null}
              {jobSheet ? (
                <div>
                  <p role="status">
                    {jobSheetStatus === "ATTACHED"
                      ? "Job sheet attached."
                      : jobSheetStatus === "PENDING"
                        ? "Job sheet is being prepared."
                        : jobSheetStatus === "UNKNOWN"
                          ? "Waiting for Xero to confirm the job sheet attachment."
                          : "Job sheet attachment failed."}
                  </p>
                  {jobSheet.error === "XERO_SCOPE_REQUIRED" ? (
                    <p>
                      Ask a Director to reconnect this Xero organisation with attachment
                      permissions.
                    </p>
                  ) : null}
                  {jobSheet.error === "JOB_SHEET_TOO_LARGE" ||
                  jobSheet.error === "VWORK_JOB_SHEET_TOO_COMPLEX" ? (
                    <p>The job sheet exceeds the size limit. Review the job files in vWork.</p>
                  ) : null}
                  {jobSheet.error === "VWORK_JOB_SHEET_MEDIA_UNSUPPORTED" ? (
                    <p>vWork could not supply a recorded job file in an image format.</p>
                  ) : null}
                  {jobSheet.error === "JOB_SHEET_XERO_ATTACHMENT_LIMIT" ? (
                    <p>The invoice already has 10 attachments in Xero.</p>
                  ) : null}
                  {jobSheetStatus === "UNKNOWN" && !jobSheet.retryScheduled ? (
                    <p>
                      Check the attachment in Xero, then retry the status check. If Xero still shows
                      the previous file, contact your administrator before attempting another
                      replacement.
                    </p>
                  ) : null}
                  {jobSheet.error === "JOB_SHEET_FILENAME_IN_USE" ? (
                    <p>An attachment with the job sheet filename already exists in Xero.</p>
                  ) : null}
                  {canManage && (jobSheetStatus === "FAILED" || jobSheetStatus === "UNKNOWN") ? (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() =>
                        void run(
                          (signal) => api.retryVworkJobSheet(entityId, job.id, signal),
                          "Job sheet retry queued.",
                        )
                      }
                    >
                      Retry job sheet attachment
                    </button>
                  ) : null}
                </div>
              ) : null}
            </dd>
          </div>
          {job.noInvoiceReason ? (
            <div>
              <dt>No invoice needed because</dt>
              <dd>{job.noInvoiceReason}</dd>
            </div>
          ) : null}
        </dl>
        <div className="stack-actions">
          {canCreate ? (
            <button
              type="button"
              className="primary"
              disabled={busy}
              onClick={() => setDialog("invoice")}
            >
              Create draft invoice
            </button>
          ) : null}
          {canManage && !job.quote && !job.deleted ? (
            <button type="button" disabled={busy} onClick={() => setDialog("quote-link")}>
              Link existing quote
            </button>
          ) : null}
          {canLink ? (
            <button type="button" disabled={busy} onClick={() => setDialog("link")}>
              Link existing invoice
            </button>
          ) : null}
          {canManage && job.invoice && status !== "INVOICED" ? (
            <button type="button" disabled={busy} onClick={() => setDialog("unlink")}>
              Unlink invoice
            </button>
          ) : null}
          {canMark ? (
            <button type="button" disabled={busy} onClick={() => setDialog("mark")}>
              Mark as Invoiced
            </button>
          ) : null}
          {canManage &&
          completed &&
          status !== "NO_INVOICE_NEEDED" &&
          status !== "INVOICED" &&
          !job.invoice ? (
            <button type="button" disabled={busy} onClick={() => setDialog("no-invoice")}>
              No invoice needed
            </button>
          ) : null}
          {canManage && status === "NO_INVOICE_NEEDED" ? (
            <button
              type="button"
              disabled={busy}
              onClick={() =>
                void run(
                  (signal) => api.reopenVworkJobInvoicing(entityId, job.id, job.version, signal),
                  "Invoicing reopened.",
                )
              }
            >
              Reopen invoicing
            </button>
          ) : null}
        </div>
      </div>
      <div className="card">
        <h2>vWork notes</h2>
        <p className="supporting">
          Note sync is tracked separately from the invoice.{" "}
          {job.note
            ? `Latest: ${noteStatusLabels[job.note.status] ?? job.note.status}.`
            : "No note has been queued."}
        </p>
        {detail.notes.length ? (
          <ul>
            {detail.notes.map((note) => (
              <li key={note.id}>
                <strong>{noteStatusLabels[note.status] ?? note.status}</strong>: {note.body}
                {note.error ? <span className="supporting"> ({note.error})</span> : null}
              </li>
            ))}
          </ul>
        ) : null}
      </div>
      <div className="card">
        <h2>History</h2>
        {detail.events.length ? (
          <ol className="activity-list">
            {detail.events.map((event) => (
              <li key={event.id}>
                {formatFetchTime(new Date(event.at))} · {event.actor?.displayName ?? event.source} ·{" "}
                {event.eventType.replaceAll("_", " ").toLowerCase()}
                {event.result ? ` (${event.result.replaceAll("_", " ").toLowerCase()})` : ""}
              </li>
            ))}
          </ol>
        ) : (
          <p>No history yet.</p>
        )}
      </div>
      {dialog === "invoice" ? (
        <InvoiceDialog
          api={api}
          job={job}
          onClose={() => setDialog(null)}
          onAccessDenied={onAccessDenied}
          onDone={(outcome) => {
            setDialog(null);
            setNotice(
              outcome === "CREATED"
                ? "Draft invoice created in Xero."
                : "An existing Xero invoice was linked.",
            );
            resource.revalidate();
            onChanged();
          }}
        />
      ) : null}
      {dialog === "mark" ? (
        <MarkInvoicedDialog
          api={api}
          entityId={entityId}
          jobs={[job]}
          onClose={() => setDialog(null)}
          onAccessDenied={onAccessDenied}
          onFinished={() => {
            resource.refresh();
            onChanged();
          }}
        />
      ) : null}
      {dialog === "quote-link" ? (
        <LinkQuoteDialog
          key={scope}
          api={api}
          entityId={entityId}
          scope={scope}
          busy={busy}
          error={action.error}
          onAccessDenied={onAccessDenied}
          onClose={() => setDialog(null)}
          onSelect={(value) =>
            void run(
              (signal) =>
                api.linkVworkJobQuote(
                  entityId,
                  job.id,
                  { version: job.version, workItemId: value },
                  signal,
                ),
              "Quote linked.",
            )
          }
        />
      ) : null}
      {dialog === "link" ? (
        <LinkInvoiceDialog
          key={scope}
          api={api}
          entityId={entityId}
          scope={scope}
          busy={busy}
          error={action.error}
          onAccessDenied={onAccessDenied}
          onClose={() => setDialog(null)}
          onSelect={(value) =>
            void run(
              (signal) =>
                api.linkVworkJobInvoice(
                  entityId,
                  job.id,
                  { version: job.version, invoiceId: value },
                  signal,
                ),
              "Invoice linked.",
            )
          }
        />
      ) : null}
      {dialog === "unlink" ? (
        <ReasonDialog
          title="Unlink the invoice"
          label="Reason"
          submit="Unlink invoice"
          busy={busy}
          error={action.error}
          onClose={() => setDialog(null)}
          onSubmit={(value) =>
            void run(
              (signal) =>
                api.unlinkVworkJobInvoice(
                  entityId,
                  job.id,
                  { version: job.version, reason: value },
                  signal,
                ),
              "Invoice unlinked.",
            )
          }
        />
      ) : null}
      {dialog === "no-invoice" ? (
        <ReasonDialog
          title="No invoice needed"
          label="Reason"
          submit="Mark as no invoice needed"
          busy={busy}
          error={action.error}
          onClose={() => setDialog(null)}
          onSubmit={(value) =>
            void run(
              (signal) =>
                api.closeVworkJobNoInvoice(
                  entityId,
                  job.id,
                  { version: job.version, reason: value },
                  signal,
                ),
              "Marked as no invoice needed.",
            )
          }
        />
      ) : null}
    </section>
  );
}
