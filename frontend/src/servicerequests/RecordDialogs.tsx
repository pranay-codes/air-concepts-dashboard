import { Button } from "../ui/Action";
import { useCallback, useEffect, useId, useState, type FormEvent } from "react";
import { ApiError, apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import { vworkStatusLabels } from "../vworkjobs/contracts";
import type { CloseReason, RecordType, RequestDetail } from "./contracts";
import { closeReasonLabels, recordTypeLabels, sentence } from "./text";
import "./serviceRequests.css";

const recordPlurals: Record<RecordType, string> = {
  APPOINTMENT: "appointments",
  QUOTE: "Xero quotes",
  JOB: "vWork jobs",
};

const recordStatus = (type: RecordType, code: string) =>
  (type === "JOB" ? vworkStatusLabels[code.toUpperCase()] : undefined) ??
  sentence(code.toUpperCase());

/** SR-FR-08: attaches an existing record of the same entity. The server refuses anything else. */
export function LinkRecordDialog({
  api,
  request,
  onClose,
  onLinked,
  onAccessDenied,
  appointmentsOnly = false,
}: {
  api: DashboardApi;
  request: RequestDetail;
  appointmentsOnly?: boolean;
  onClose(): void;
  onLinked(): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const [type, setType] = useState<RecordType>(appointmentsOnly ? "APPOINTMENT" : "QUOTE");
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
  const [selected, setSelected] = useState("");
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

  // Appointments are searched by address, not by a record number.
  const searchLabel =
    type === "APPOINTMENT" ? "Search by customer or address" : "Search by number or customer";
  const searching = text.trim() !== search || resource.status === "loading";
  const items = searching ? [] : (resource.data?.items ?? []);
  // Only a record that is on screen can be linked.
  const recordId = items.find((item) => item.id === selected)?.id;

  async function link(event: FormEvent) {
    event.preventDefault();
    if (busy || !recordId) return;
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
    <Modal title="Link a record" className="link-record" onClose={() => !busy && onClose()}>
      <p className="supporting">
        Records from {request.summary.entityName} that are not on another request.
      </p>
      <form noValidate onSubmit={(event) => void link(event)}>
        <div className="link-record-filters">
          <div className="request-field">
            <label htmlFor={`${ids}-type`}>Record type</label>
            <select
              id={`${ids}-type`}
              value={type}
              disabled={busy}
              onChange={(event) => {
                setType(event.target.value as RecordType);
                setSelected("");
              }}
            >
              {Object.entries(recordTypeLabels)
                .filter(([value]) => !appointmentsOnly || value === "APPOINTMENT")
                .map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
            </select>
          </div>
          <div className="request-field">
            <label htmlFor={`${ids}-search`}>{searchLabel}</label>
            <input
              id={`${ids}-search`}
              data-autofocus
              type="search"
              autoComplete="off"
              maxLength={100}
              value={text}
              disabled={busy}
              onChange={(event) => {
                setText(event.target.value);
                setSelected("");
              }}
              onKeyDown={(event) => {
                if (event.key === "Enter") event.preventDefault();
              }}
            />
          </div>
        </div>
        <div className="link-record-results">
          {searching ? (
            <p role="status">Searching…</p>
          ) : resource.error ? (
            <Failure error={resource.error} onRetry={resource.refresh} label="Retry search" />
          ) : items.length ? (
            <fieldset disabled={busy}>
              <legend className="visually-hidden">Matching {recordPlurals[type]}</legend>
              {items.map((item) => (
                <label key={item.id} className="link-record-row">
                  <input
                    type="radio"
                    name={`${ids}-record`}
                    checked={item.id === recordId}
                    onChange={() => setSelected(item.id)}
                  />
                  <span className="link-record-number">{item.label}</span>
                  <span className="link-record-customer">{item.customerName}</span>
                  {item.detail ? (
                    <span className="badge neutral">{recordStatus(type, item.detail)}</span>
                  ) : null}
                </label>
              ))}
            </fieldset>
          ) : (
            <p role="status">
              {search
                ? `No ${recordPlurals[type]} match “${search}”.`
                : `No ${recordPlurals[type]} are available to link.`}
            </p>
          )}
        </div>
        {!searching && resource.data?.more ? (
          <p className="supporting">Showing the first {items.length}. Search to narrow the list.</p>
        ) : null}
        {error ? (
          <p role="alert" className="request-field-error">
            {error}
          </p>
        ) : null}
        <div className="dialog-actions">
          <Button variant="primary" type="submit" disabled={!recordId || busy}>
            {busy ? "Linking…" : "Link record"}
          </Button>
          <Button variant="tertiary" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </div>
      </form>
    </Modal>
  );
}

/** Confirms taking a quote off a request. Only the link goes: the quote stays in Xero. */
export function RemoveQuoteDialog({
  api,
  request,
  quote,
  onClose,
  onRemoved,
  onFailed,
  onAccessDenied,
}: {
  api: DashboardApi;
  request: RequestDetail;
  quote: { id: string; label: string };
  onClose(): void;
  onRemoved(): void;
  onFailed(): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const { id, reference, version } = request.summary;

  async function remove() {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.unlink(id, version, "QUOTE", quote.id);
      onRemoved();
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
      setBusy(false);
      // The request may have changed, so a retry needs its latest version.
      onFailed();
    }
  }

  return (
    <Modal
      title={`Remove ${quote.label}`}
      className="request-modal"
      describedBy={`${ids}-effect`}
      onClose={() => !busy && onClose()}
    >
      <p id={`${ids}-effect`}>
        This removes the link between {quote.label} and service request {reference}. The quote is
        not deleted in Xero.
      </p>
      {error ? (
        <p role="alert" className="request-field-error">
          {error}
        </p>
      ) : null}
      <div className="dialog-actions">
        <Button variant="tertiary" data-autofocus disabled={busy} onClick={onClose}>
          Cancel
        </Button>
        <Button variant="destructive" busy={busy} onClick={() => void remove()}>
          {busy ? "Removing…" : "Remove Quote"}
        </Button>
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
          <Button variant="primary" type="submit" busy={busy}>
            Close request
          </Button>
          <Button variant="tertiary" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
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
