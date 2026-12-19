import { Button, recordPath, Link } from "../ui/Action";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { ApiError, isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { formatDate, formatMoney } from "../ui/format";
import { Modal } from "../ui/Modal";
import { PageHeader } from "../ui/PageHeader";
import { ActivityTimeline } from "./ActivityTimeline";
import { CreateJobForm } from "./CreateJobForm";
import type { WorkItemDetail } from "./contracts";
import { attentionLabel, flagLabel, quoteStatusLabels, stageLabels } from "./stageText";
import { vworkJobIssueText } from "./vworkJobIssue";
import { RequestChip } from "../servicerequests/RequestChip";
import { QuoteDocument } from "../quotes/QuoteDocument";
import { QuoteRequestActions } from "../servicerequests/QuoteRequestActions";
import { useRefreshOnSync } from "../sync/syncRevision";
import { businessToday } from "./myWorkModel";

/** Outcomes where Xero may already have changed: the page must not offer another write until reviewed. */
const holdCodes = new Set(["EXTERNAL_OUTCOME_UNKNOWN", "QUOTE_ACCEPT_RECORD_FAILED"]);

type Dialog = "accept" | "close-lost" | null;

export function JobDetail({
  api,
  entity,
  profile,
  itemId,
  onBack,
  onDirty,
  onChanged,
  onAccessDenied,
  backLabel = "Back to jobs",
  focusFollowUp = false,
  onOpenVworkJob,
  readOnly = false,
  startEditing = false,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  itemId: string;
  onBack(): void;
  onDirty(value: boolean): void;
  onChanged(): void;
  onAccessDenied(): void;
  backLabel?: string;
  focusFollowUp?: boolean;
  onOpenVworkJob?(vworkJobId: string): void;
  readOnly?: boolean;
  /** Open the quote editor on arrival. */
  startEditing?: boolean;
}) {
  const scope = `${profile.subject}:${profile.role}:${entity.id}:${itemId}`;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.workItem(entity.id, itemId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, itemId, onAccessDenied],
  );
  const resource = useResource(scope, load);
  useRefreshOnSync(resource.revalidate, entity.id);
  return (
    <section aria-label="Job detail">
      {resource.status === "loading" ? <Loading label="Loading job…" /> : null}
      {resource.status === "error" ? (
        <>
          <Button onClick={onBack}>{backLabel}</Button>
          <Failure error={resource.error} onRetry={resource.refresh} label="Retry job" />
        </>
      ) : null}
      {resource.data && resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry job" />
      ) : null}
      {resource.data ? (
        <DetailContent
          startEditing={startEditing}
          readOnly={readOnly}
          api={api}
          entity={entity}
          profile={profile}
          itemId={itemId}
          value={resource.data}
          onBack={onBack}
          onDirty={onDirty}
          onChanged={onChanged}
          onReload={resource.refresh}
          onAccessDenied={onAccessDenied}
          backLabel={backLabel}
          focusFollowUp={focusFollowUp}
          onOpenVworkJob={onOpenVworkJob}
        />
      ) : null}
    </section>
  );
}

function DetailContent({
  api,
  entity,
  profile,
  itemId,
  value,
  onBack,
  onDirty,
  onChanged,
  onReload,
  onAccessDenied,
  backLabel,
  focusFollowUp,
  onOpenVworkJob,
  readOnly,
  startEditing,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  itemId: string;
  value: WorkItemDetail;
  onBack(): void;
  onDirty(value: boolean): void;
  onChanged(): void;
  onReload(): void;
  onAccessDenied(): void;
  backLabel: string;
  focusFollowUp: boolean;
  onOpenVworkJob?(vworkJobId: string): void;
  readOnly: boolean;
  startEditing: boolean;
}) {
  const [saved, setSaved] = useState<WorkItemDetail | null>(null);
  const current = saved && saved.summary.version >= value.summary.version ? saved : value;
  const [notes, setNotes] = useState(current.notes ?? "");
  const [date, setDate] = useState(current.summary.followUpDate ?? "");
  const [justSaved, setJustSaved] = useState(false);
  const [dialog, setDialog] = useState<Dialog>(null);
  const [reason, setReason] = useState("");
  const [reasonError, setReasonError] = useState(false);
  const [message, setMessage] = useState("");
  const [jobFormOpen, setJobFormOpen] = useState(false);
  const [retryOperationId, setRetryOperationId] = useState<string | undefined>();
  const [jobFormDirty, setJobFormDirty] = useState(false);
  const [jobSubmitted, setJobSubmitted] = useState(false);
  const [quoteDirty, setQuoteDirty] = useState(false);
  // A failed notes save is reported beside the form; every other failure is reported at the top.
  const [notesSaveFailed, setNotesSaveFailed] = useState(false);
  const action = useAction(`${entity.id}:${itemId}`);
  const dirty = notes !== (current.notes ?? "") || date !== (current.summary.followUpDate ?? "");
  const customer = current.summary.customerName || "Customer not recorded";
  const total = formatMoney(current.summary.quoteTotal, current.summary.currency);
  const holdAccept = action.error instanceof ApiError && holdCodes.has(action.error.code);
  useEffect(() => {
    const target =
      (focusFollowUp ? document.getElementById("job-follow-up") : null) ??
      document.getElementById("job-detail-heading");
    target?.focus();
  }, [focusFollowUp]);
  useEffect(() => {
    onDirty(dirty || jobFormDirty || quoteDirty);
    return () => onDirty(false);
  }, [dirty, jobFormDirty, quoteDirty, onDirty]);
  function back() {
    if (
      (dirty || quoteDirty) &&
      !window.confirm("Discard unsaved changes before returning to jobs?")
    )
      return;
    onDirty(false);
    onBack();
  }
  function discardNotes() {
    setNotes(current.notes ?? "");
    setDate(current.summary.followUpDate ?? "");
    setJustSaved(false);
  }
  function failure(error: unknown) {
    if (isAccessFailure(error)) onAccessDenied();
    if (error instanceof ApiError && error.code === "WORK_ITEM_CHANGED") {
      setSaved(null);
      onReload();
    }
    if (error instanceof ApiError && holdCodes.has(error.code)) {
      // Show the held state in place of the stale view; the server, not the page, decides what happens next.
      setSaved(null);
      onReload();
    }
  }
  async function save(event: FormEvent) {
    event.preventDefault();
    if (!dirty || action.busy) return;
    setNotesSaveFailed(false);
    const result = await action.run(
      (signal) =>
        api.updateWorkItem(
          entity.id,
          itemId,
          {
            version: current.summary.version,
            notes,
            ...(date ? { followUpDate: date } : { clearFollowUp: true }),
          },
          signal,
        ),
      (error) => {
        failure(error);
        setNotesSaveFailed(true);
        requestAnimationFrame(() => document.getElementById("job-notes")?.focus());
      },
    );
    if (result) {
      setSaved(result);
      setNotes(result.notes ?? "");
      setDate(result.summary.followUpDate ?? "");
      onDirty(false);
      onChanged();
      setJustSaved(true);
    }
  }
  async function close(event: FormEvent) {
    event.preventDefault();
    if (dialog === null || dialog === "accept") return;
    if (!reason.trim() || reason.length > 500) {
      setReasonError(true);
      document.getElementById("job-close-reason")?.focus();
      return;
    }
    setNotesSaveFailed(false);
    const result = await action.run(
      (signal) =>
        api.closeWorkItem(
          entity.id,
          itemId,
          dialog,
          { version: current.summary.version, reason },
          signal,
        ),
      failure,
    );
    if (result) {
      setSaved(result);
      setDialog(null);
      onChanged();
      setMessage("Job closed.");
      requestAnimationFrame(() => document.getElementById("job-detail-heading")?.focus());
    }
  }
  async function acceptQuote() {
    setNotesSaveFailed(false);
    const result = await action.run(
      (signal) => api.markQuoteAccepted(entity.id, itemId, current.summary.version, signal),
      failure,
    );
    if (result) {
      setSaved(result);
      setDialog(null);
      setMessage("Quote accepted in Xero. The job is now To schedule.");
      onChanged();
      requestAnimationFrame(() => document.getElementById("job-detail-heading")?.focus());
    }
  }
  async function lookup(operation: string) {
    setNotesSaveFailed(false);
    const result = await action.run(
      (signal) => api.lookupVworkOperation(entity.id, itemId, operation, signal),
      failure,
    );
    if (result) {
      setSaved(null);
      setMessage(
        result.outcome === "LINKED_EXISTING"
          ? "vWork job linked."
          : "No matching vWork job was found. You can review the details and retry.",
      );
      onReload();
      onChanged();
    }
  }
  async function changeArchive(archive: boolean) {
    const result = await action.run(
      (signal) => api.setQuoteArchived(entity.id, itemId, current.summary.version, archive, signal),
      failure,
    );
    if (result) {
      setSaved(result);
      setMessage(
        archive
          ? "Quote archived in the dashboard. It remains in Xero."
          : "Quote restored to the dashboard.",
      );
      onChanged();
    }
  }
  const allowed = new Set(readOnly || current.summary.archived ? [] : current.allowedActions);
  if (jobFormOpen)
    return (
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={itemId}
        profile={profile}
        onDirty={setJobFormDirty}
        onAccessDenied={onAccessDenied}
        retryOperationId={retryOperationId}
        onCancel={() => {
          if (jobFormDirty && !window.confirm("Discard unsaved job details?")) return;
          setJobFormDirty(false);
          setJobFormOpen(false);
          onReload();
        }}
        onCompleted={() => {
          setJobFormDirty(false);
          setJobFormOpen(false);
          setJobSubmitted(true);
          setMessage("vWork job created. It is now managed on the vWork jobs page.");
          onReload();
          onChanged();
        }}
      />
    );
  const attention = current.summary.attention;
  const followUp = current.summary.followUpDate;
  const owner = current.summary.owner?.displayName;
  const quoteStatus =
    quoteStatusLabels[current.summary.xeroQuoteStatus] ?? current.summary.xeroQuoteStatus;
  const hasPrimaryAction =
    allowed.has("MARK_ACCEPTED") || (allowed.has("CREATE_JOB") && !jobSubmitted);
  const canManageArchive =
    !readOnly &&
    (profile.role === "DIRECTOR" ||
      profile.role === "FINANCIAL_ADMIN" ||
      current.summary.owner?.id === profile.subject);
  const canArchive =
    current.summary.xeroQuoteStatus === "SENT" &&
    current.summary.quoteExpiryDate &&
    current.summary.quoteExpiryDate < businessToday();
  const noteStatus = action.busy
    ? "Saving…"
    : dirty
      ? "Unsaved changes"
      : justSaved
        ? "Changes saved."
        : "";
  return (
    <>
      <Button variant="tertiary" className="back-button" onClick={back}>
        <span aria-hidden="true">‹ </span>
        {backLabel}
      </Button>

      <PageHeader
        title={current.summary.quoteNumber}
        headingId="job-detail-heading"
        headingTabIndex={-1}
        context={
          <>
            <strong>{entity.displayName}</strong> · <span>{customer}</span>
          </>
        }
        actions={
          hasPrimaryAction || (canManageArchive && (current.summary.archived || canArchive)) ? (
            <section className="header-actions" aria-label="Next action">
              {allowed.has("MARK_ACCEPTED") ? (
                <Button
                  variant="primary"
                  disabled={action.busy || dirty}
                  onClick={() => {
                    setReason("");
                    setDialog("accept");
                  }}
                >
                  Accept quote in Xero
                </Button>
              ) : null}
              {allowed.has("CREATE_JOB") && !jobSubmitted ? (
                <Button
                  variant="primary"
                  onClick={() => {
                    if (dirty && !window.confirm("Discard unsaved changes before creating a job?"))
                      return;
                    setNotes(current.notes ?? "");
                    setDate(current.summary.followUpDate ?? "");
                    setRetryOperationId(undefined);
                    setJobFormOpen(true);
                  }}
                >
                  Create vWork job
                </Button>
              ) : null}
              {canManageArchive && (current.summary.archived || canArchive) ? (
                <Button
                  disabled={action.busy || dirty}
                  onClick={() => void changeArchive(!current.summary.archived)}
                >
                  {current.summary.archived ? "Restore quote" : "Archive quote"}
                </Button>
              ) : null}
            </section>
          ) : null
        }
      />

      {api.serviceRequests && !current.summary.archived ? (
        <QuoteRequestActions
          api={api}
          entity={entity}
          profile={profile}
          quoteId={itemId}
          customerName={current.summary.customerName ?? ""}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
        />
      ) : null}

      <dl className="status-strip" aria-label="Job summary">
        {current.summary.archived ? (
          <div>
            <dt>Dashboard</dt>
            <dd>Archived</dd>
          </div>
        ) : null}
        <div>
          <dt>Stage</dt>
          <dd>{stageLabels[current.summary.stage]}</dd>
        </div>
        <div>
          <dt>Xero quote</dt>
          <dd>{quoteStatus}</dd>
        </div>
        <div>
          <dt>Owner</dt>
          <dd>{owner ?? "Not assigned"}</dd>
        </div>
        <div>
          <dt>Follow-up</dt>
          <dd>{followUp ? formatDate(followUp) : "Not set"}</dd>
        </div>
        <div>
          <dt>Total</dt>
          <dd className="money">{total}</dd>
        </div>
        <div>
          <dt>Job ID</dt>
          <dd>{current.summary.jobId || "Not recorded"}</dd>
        </div>
      </dl>

      {current.summary.flags.some((flag) => flag !== "JOB_ID_MISSING") ? (
        <div className="badge-row" aria-label="Data checks">
          {current.summary.flags
            .filter((flag) => flag !== "JOB_ID_MISSING")
            .map((flag) => (
              <span key={flag} className="badge warning">
                {flagLabel(flag)}
              </span>
            ))}
        </div>
      ) : null}

      <RequestChip api={api} entityId={entity.id} type="QUOTE" recordId={itemId} />
      {message ? (
        <p role="status" className="notice success">
          {message}
        </p>
      ) : null}
      {action.error && !notesSaveFailed && !dialog ? <Failure error={action.error} /> : null}

      {vworkJobIssueText(current.vworkJobIssue) ? (
        <p className="notice warning">{vworkJobIssueText(current.vworkJobIssue)}</p>
      ) : null}
      {attention.length ? (
        <section className="attention-panel" aria-labelledby="job-attention-title">
          <h2 id="job-attention-title">Needs attention</h2>
          <ul>
            {attention.map((code) => (
              <li key={code}>{attentionLabel(code, current.summary.stage)}</li>
            ))}
          </ul>
        </section>
      ) : null}
      {current.operations
        .filter(
          (operation) => operation.kind === "VWORK_CREATE_JOB" && operation.status === "UNKNOWN",
        )
        .map((operation) => (
          <section key={operation.id} aria-label="Unconfirmed vWork job" className="notice warning">
            <p>
              The vWork job creation outcome is unconfirmed. Check for the job before trying again.
            </p>
            {!readOnly && operation.allowLookup ? (
              <Button disabled={action.busy || dirty} onClick={() => void lookup(operation.id)}>
                {action.busy ? "Checking…" : "Look up vWork job"}
              </Button>
            ) : null}
          </section>
        ))}
      {current.operations
        .filter((operation) => !readOnly && operation.allowRetry)
        .map((operation) => (
          <section key={operation.id} aria-label="Failed vWork job" className="notice warning">
            <p>The previous job creation failed. Review the details before trying again.</p>
            <Button
              disabled={action.busy || dirty}
              onClick={() => {
                setRetryOperationId(operation.id);
                setJobFormOpen(true);
              }}
            >
              Retry vWork job
            </Button>
          </section>
        ))}

      <div className="job-layout">
        <div className="job-main">
          {current.summary.archived ? null : (
            <QuoteDocument
              api={api}
              entityId={entity.id}
              itemId={itemId}
              subject={`${profile.subject}:${profile.role}`}
              startEditing={startEditing && !readOnly}
              onDirty={setQuoteDirty}
              onSaved={onReload}
              onAccessDenied={onAccessDenied}
            />
          )}
          <section className="card" aria-labelledby="job-notes-title">
            <h2 id="job-notes-title">Follow-up and notes</h2>
            {allowed.has("EDIT_NOTES") ? (
              <form onSubmit={save} className="detail-form">
                <div className="field">
                  <label htmlFor="job-follow-up">Follow-up date</label>
                  <input
                    id="job-follow-up"
                    className="date-compact"
                    type="date"
                    value={date}
                    onChange={(event) => {
                      setDate(event.target.value);
                      setJustSaved(false);
                    }}
                  />
                  <p className="supporting">Optional. Clear the date to remove the follow-up.</p>
                </div>
                <div className="field">
                  <label htmlFor="job-notes">Notes</label>
                  <textarea
                    id="job-notes"
                    rows={6}
                    maxLength={4000}
                    aria-describedby={
                      notesSaveFailed && action.error
                        ? "job-notes-count job-notes-error"
                        : "job-notes-count"
                    }
                    value={notes}
                    onChange={(event) => {
                      setNotes(event.target.value);
                      setJustSaved(false);
                    }}
                    onKeyDown={(event) => {
                      if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) {
                        event.preventDefault();
                        event.currentTarget.form?.requestSubmit();
                      }
                    }}
                  />
                  <p id="job-notes-count" className="supporting">
                    {notes.length} of 4,000 characters
                    <span className="visually-hidden">. Press Ctrl or Cmd with Enter to save.</span>
                  </p>
                </div>
                {notesSaveFailed && action.error ? (
                  <div id="job-notes-error" className="form-error">
                    <Failure error={action.error} />
                  </div>
                ) : null}
                <div className="form-footer">
                  <div className="form-actions">
                    <Button variant="primary" type="submit" disabled={!dirty || action.busy}>
                      {action.busy ? "Saving…" : "Save changes"}
                    </Button>
                    <Button
                      variant="tertiary"
                      disabled={!dirty || action.busy}
                      onClick={discardNotes}
                    >
                      Discard changes
                    </Button>
                  </div>
                  <p role="status" className="supporting form-status">
                    {noteStatus}
                  </p>
                </div>
              </form>
            ) : (
              <>
                <p>Follow-up: {followUp ? formatDate(followUp) : "Not set"}</p>
                <p>{current.notes || "No notes recorded"}</p>
              </>
            )}
          </section>

          <section className="card" aria-labelledby="job-activity-title">
            <h2 id="job-activity-title">Activity</h2>
            <ActivityTimeline events={current.events} />
          </section>
        </div>

        <aside className="job-side">
          <section className="card" aria-labelledby="job-vwork-title">
            <h2 id="job-vwork-title">vWork job</h2>
            {current.summary.vworkJobId ? (
              <>
                <p className="supporting">
                  This quote's workflow is complete. The job's status, invoicing and notes are
                  managed on the vWork jobs page.
                </p>
                <div className="stack-actions">
                  {onOpenVworkJob ? (
                    <Link
                      href={recordPath(
                        "vworkjobs",
                        entity.id,
                        current.summary.vworkJobId as string,
                      )}
                      onNavigate={() => onOpenVworkJob(current.summary.vworkJobId as string)}
                    >
                      View in vWork jobs
                    </Link>
                  ) : null}
                  {current.links?.vworkJobUrl ? (
                    <Link
                      href={current.links.vworkJobUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      Open in vWork
                    </Link>
                  ) : null}
                </div>
              </>
            ) : (
              <p className="supporting">No vWork job has been created for this quote yet.</p>
            )}
            {current.links?.xeroQuoteUrl ? (
              <p>
                <Link href={current.links.xeroQuoteUrl} target="_blank" rel="noopener noreferrer">
                  Open quote in Xero
                </Link>
              </p>
            ) : null}
          </section>

          {allowed.has("CLOSE_LOST") ? (
            <section className="card" aria-labelledby="job-close-title">
              <h2 id="job-close-title">Close this job</h2>
              <p className="supporting">Closing needs a reason.</p>
              <div className="stack-actions">
                {allowed.has("CLOSE_LOST") ? (
                  <Button
                    variant="destructive"
                    disabled={action.busy || dirty}
                    onClick={() => {
                      setReason("");
                      setReasonError(false);
                      setDialog("close-lost");
                    }}
                  >
                    Close as lost
                  </Button>
                ) : null}
              </div>
            </section>
          ) : null}
        </aside>
      </div>

      {dialog === "accept" ? (
        <Modal
          title="Accept quote in Xero"
          onClose={() => {
            if (!action.busy) setDialog(null);
          }}
        >
          {action.error ? <Failure error={action.error} /> : null}
          <dl className="detail-metadata">
            <div>
              <dt>Organisation</dt>
              <dd>{entity.displayName}</dd>
            </div>
            <div>
              <dt>Quote</dt>
              <dd>{current.summary.quoteNumber}</dd>
            </div>
            <div>
              <dt>Customer</dt>
              <dd>{customer}</dd>
            </div>
            <div>
              <dt>Total</dt>
              <dd className="money">{total}</dd>
            </div>
          </dl>
          <p>
            Xero will show this quote as accepted. The job moves to To schedule, and its owner
            becomes the Service Manager.
          </p>
          <p className="supporting">
            If Xero&apos;s outcome cannot be confirmed, the job is held for review and is not
            retried automatically.
          </p>
          <div className="dialog-actions">
            <Button
              variant="primary"
              disabled={action.busy || holdAccept}
              onClick={() => void acceptQuote()}
            >
              {action.busy ? "Accepting…" : "Accept in Xero"}
            </Button>
            <Button
              variant="tertiary"
              data-autofocus
              disabled={action.busy}
              onClick={() => setDialog(null)}
            >
              Cancel
            </Button>
          </div>
        </Modal>
      ) : null}
      {dialog === "close-lost" ? (
        <Modal
          title="Close as lost"
          onClose={() => {
            if (!action.busy) setDialog(null);
          }}
        >
          {action.error ? <Failure error={action.error} /> : null}
          <p>
            {entity.displayName} · {current.summary.quoteNumber} · Job ID:{" "}
            {current.summary.jobId || "Not recorded"}
          </p>
          <form onSubmit={close}>
            <label htmlFor="job-close-reason">Reason</label>
            <textarea
              id="job-close-reason"
              data-autofocus
              value={reason}
              maxLength={500}
              onChange={(event) => {
                setReason(event.target.value);
                setReasonError(false);
              }}
            />
            {reasonError ? <p role="alert">Enter a reason of 1–500 characters.</p> : null}
            <div className="dialog-actions">
              <Button variant="destructive" type="submit" busy={action.busy}>
                {action.busy ? "Closing…" : "Confirm closure"}
              </Button>
              <Button variant="tertiary" disabled={action.busy} onClick={() => setDialog(null)}>
                Cancel
              </Button>
            </div>
          </form>
        </Modal>
      ) : null}
    </>
  );
}
