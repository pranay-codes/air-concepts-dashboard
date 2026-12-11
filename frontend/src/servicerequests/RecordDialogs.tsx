import { useCallback, useEffect, useId, useState, type FormEvent } from "react";
import { ApiError, apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import type { CloseReason, RecordType, RequestDetail } from "./contracts";
import { closeReasonLabels, recordTypeLabels } from "./text";
import "./serviceRequests.css";

/** SR-FR-08: attaches an existing record of the same entity. The server refuses anything else. */
export function LinkRecordDialog({
  api,
  request,
  onClose,
  onLinked,
  onAccessDenied,
}: {
  api: DashboardApi;
  request: RequestDetail;
  onClose(): void;
  onLinked(): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const [type, setType] = useState<RecordType>("QUOTE");
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => {
    const timer = setTimeout(() => setSearch(text.trim()), 300);
    return () => clearTimeout(timer);
  }, [text]);
  const entityId = request.summary.entityId;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.choices(entityId, type, search, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, type, search, onAccessDenied],
  );
  const resource = useResource(JSON.stringify(["request-choices", entityId, type, search]), load);

  async function link(recordId: string) {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.link(request.summary.id, request.summary.version, type, recordId);
      onLinked();
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
      setBusy(false);
    }
  }

  return (
    <Modal title="Link a record" className="request-modal" onClose={() => !busy && onClose()}>
      <p className="supporting">
        Records from {request.summary.entityName} that are not on another request.
      </p>
      {error ? (
        <p role="alert" className="request-field-error">
          {error}
        </p>
      ) : null}
      <div className="request-field">
        <label htmlFor={`${ids}-type`}>Record type</label>
        <select
          id={`${ids}-type`}
          value={type}
          onChange={(event) => setType(event.target.value as RecordType)}
        >
          {Object.entries(recordTypeLabels).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </div>
      <div className="request-field">
        <label htmlFor={`${ids}-search`}>Search by number or customer</label>
        <input
          id={`${ids}-search`}
          type="search"
          maxLength={100}
          value={text}
          onChange={(event) => setText(event.target.value)}
        />
      </div>
      {resource.status === "loading" ? <p role="status">Searching…</p> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry search" />
      ) : null}
      {resource.data ? (
        resource.data.items.length ? (
          <ul className="request-choices">
            {resource.data.items.map((choice) => (
              <li key={choice.id}>
                <button type="button" disabled={busy} onClick={() => void link(choice.id)}>
                  {[choice.label, choice.customerName, choice.detail].filter(Boolean).join(" · ")}
                </button>
              </li>
            ))}
          </ul>
        ) : (
          <p>No matching records.</p>
        )
      ) : null}
      {resource.data?.more ? <p className="supporting">Search to narrow the list.</p> : null}
      <div className="action-row">
        <button type="button" onClick={onClose} disabled={busy}>
          Cancel
        </button>
      </div>
    </Modal>
  );
}

/** SR-FR-24: closing needs a reason and note; unfinished work needs a Director to confirm. */
export function CloseRequestDialog({
  api,
  request,
  onClose,
  onClosed,
  onAccessDenied,
}: {
  api: DashboardApi;
  request: RequestDetail;
  onClose(): void;
  onClosed(): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const [reason, setReason] = useState<CloseReason>(suggestedReason(request));
  const [note, setNote] = useState("");
  const [needsConfirmation, setNeedsConfirmation] = useState(false);
  const [confirmed, setConfirmed] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const missing = submitted && !note.trim();

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    setSubmitted(true);
    if (!note.trim()) return;
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.close(request.summary.id, {
        version: request.summary.version,
        reason,
        note: note.trim(),
        confirmUnfinishedWork: confirmed,
      });
      onClosed();
    } catch (failure) {
      if (failure instanceof ApiError && failure.code === "SERVICE_REQUEST_UNFINISHED_WORK")
        setNeedsConfirmation(true);
      else if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
      setBusy(false);
    }
  }

  return (
    <Modal
      title={`Close ${request.summary.reference}`}
      className="request-modal"
      onClose={() => !busy && onClose()}
    >
      <form noValidate onSubmit={(event) => void submit(event)}>
        {error ? (
          <p role="alert" className="request-field-error">
            {error}
          </p>
        ) : null}
        <div className="request-field">
          <label htmlFor={`${ids}-reason`}>Reason</label>
          <select
            id={`${ids}-reason`}
            value={reason}
            onChange={(event) => setReason(event.target.value as CloseReason)}
          >
            {Object.entries(closeReasonLabels).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </div>
        <div className="request-field">
          <label htmlFor={`${ids}-note`}>Closing note</label>
          <textarea
            id={`${ids}-note`}
            rows={3}
            maxLength={500}
            value={note}
            aria-invalid={missing || undefined}
            aria-describedby={missing ? `${ids}-note-error` : undefined}
            onChange={(event) => setNote(event.target.value)}
          />
          {missing ? (
            <p id={`${ids}-note-error`} className="request-field-error">
              Add a closing note.
            </p>
          ) : null}
        </div>
        {needsConfirmation ? (
          <label className="checkbox-label">
            <input
              type="checkbox"
              checked={confirmed}
              onChange={(event) => setConfirmed(event.target.checked)}
            />
            Close even though a linked job is unfinished
          </label>
        ) : null}
        <div className="action-row">
          <button type="submit" className="primary" disabled={busy}>
            Close request
          </button>
          <button type="button" onClick={onClose} disabled={busy}>
            Cancel
          </button>
        </div>
      </form>
    </Modal>
  );
}

function suggestedReason(request: RequestDetail): CloseReason {
  const outcome = [...request.appointments].reverse().find((a) => a.outcome)?.outcome;
  if (outcome === "RESOLVED_ON_SITE") return "RESOLVED";
  if (outcome === "NO_QUOTE_NEEDED") return "NO_QUOTE_NEEDED";
  if (outcome === "CUSTOMER_DECLINED") return "CUSTOMER_DECLINED";
  return "OTHER";
}
