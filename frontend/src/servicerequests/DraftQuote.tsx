import { Button } from "../ui/Action";
import { useCallback, useId, useState, type FormEvent } from "react";
import { ApiError, apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Modal } from "../ui/Modal";
import { VworkTemplateSelect } from "../scheduling/VworkTemplateSelect";
import { QuoteLineEditor } from "../quotes/QuoteLineEditor";
import {
  fromSaved,
  lineProblems,
  MAX_LINES,
  newLine,
  nextKey,
  type LineValue,
} from "../quotes/lines";
import type { QuotePreparation } from "../quotes/SavedQuoteDetails";
import { dateLabel, localInput } from "../scheduling/calendarModel";
import type { RequestDetail } from "./contracts";

const attemptProblems: Record<string, string> = {
  XERO_QUOTE_REJECTED: "Xero rejected the quote.",
  XERO_ACCESS_REJECTED: "Xero refused access.",
  XERO_RATE_LIMITED: "Xero was busy.",
  XERO_CONNECTION_UNAVAILABLE: "Xero was not connected.",
  FINANCIAL_ADMIN_NOT_CONFIGURED: "No Financial Admin is set for this organisation.",
  QUOTE_DETAILS_REQUIRE_REVIEW: "The customer or request details need checking.",
};

const readinessText: Record<"SITE_ADDRESS" | "PHONE", string> = {
  SITE_ADDRESS: "a physical site address (not a PO Box)",
  PHONE: "a phone or mobile number on the request (the Xero contact's phone is used if it has one)",
};

/** DEF-096: what happened to the last draft quote, and the way to create one. */
export function DraftQuoteActions({
  api,
  detail,
  onCreated,
  onStale,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  detail: RequestDetail;
  onCreated(): void;
  onStale(): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  const reason = useId();
  const [open, setOpen] = useState(false);
  const state = detail.draftQuote;
  if (!state) return null;
  return (
    <>
      {state.progress === "IN_PROGRESS" ? (
        <p role="status" className="supporting">
          A draft quote is being created in Xero. Refresh shortly to see it.
        </p>
      ) : null}
      {state.progress === "FAILED" ? (
        <p className="notice warning">
          The draft quote was not created.{" "}
          {attemptProblems[state.errorCode ?? ""] ?? "Check the request and try again."}
        </p>
      ) : null}
      {state.progress === "UNCONFIRMED" ? (
        <p className="notice warning">
          An earlier attempt may have created a quote. Check Xero before creating another, or link
          the existing quote to this request.
        </p>
      ) : null}
      {state.canCreate ? (
        <div className="request-quote-create">
          <Button
            disabled={!!state.blockedReason}
            aria-describedby={state.blockedReason ? reason : undefined}
            onClick={() => setOpen(true)}
          >
            Create draft quote
          </Button>
          {state.blockedReason ? (
            <p id={reason} className="supporting">
              {state.blockedReason}
            </p>
          ) : null}
        </div>
      ) : null}
      {open ? (
        <DraftQuoteDialog
          api={api}
          detail={detail}
          onDirty={onDirty}
          onStale={onStale}
          onAccessDenied={onAccessDenied}
          onClose={() => setOpen(false)}
          onCreated={() => {
            setOpen(false);
            onCreated();
          }}
        />
      ) : null}
    </>
  );
}

/** QP-03: every visit's saved lines in visit order, so nothing captured on site is typed again. */
function prefill(preparations: QuotePreparation[]) {
  const lines: LineValue[] = [];
  for (const visit of preparations)
    lines.push(...fromSaved(visit.lines, nextKey(lines), visit.entryId));
  return lines.length ? lines.slice(0, MAX_LINES) : [newLine([])];
}

export function DraftQuoteDialog({
  api,
  detail,
  onClose,
  onCreated,
  onStale,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  detail: RequestDetail;
  onClose(): void;
  onCreated(): void;
  onStale(): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const state = detail.draftQuote!;
  const preparations = detail.quotePreparations ?? [];
  const [lines, setLines] = useState(() => prefill(preparations));
  const [expiryDate, setExpiryDate] = useState(state.defaultExpiryDate);
  const [confirmed, setConfirmed] = useState(false);
  const [operationId, setOperationId] = useState(() => crypto.randomUUID());
  const [dirty, setDirty] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [templateRef, setTemplateRef] = useState(state.suggestedVworkTemplateRef ?? "");
  const [templateAttempt, setTemplateAttempt] = useState(0);
  const entityId = detail.summary.entityId;
  const loadTemplates = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.scheduleVworkTemplates(entityId, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, onAccessDenied],
  );
  const templateResource = useResource(
    JSON.stringify(["draft-quote-templates", entityId, templateAttempt]),
    loadTemplates,
  );
  const templates = templateResource.data ?? null;
  const templatesFailed = templateResource.status === "error";
  // A suggestion that is no longer an available template is not sent.
  const chosenTemplate = templates?.some((t) => t.id === templateRef) ? templateRef : "";
  const readiness = state.jobReadiness ?? [];

  const incomplete = lines.filter((line) => Object.values(lineProblems(line, true)).some(Boolean));
  const captured = preparations.reduce((count, visit) => count + visit.lines.length, 0);
  const visitLabel = (visitId: string) => {
    const visit = preparations.find((p) => p.entryId === visitId);
    return visit && `from the visit on ${dateLabel(localInput(visit.visitStartsAt).slice(0, 10))}`;
  };

  function edit(update: () => void) {
    update();
    setError("");
    setDirty(true);
    onDirty(true);
  }
  function close() {
    if (busy) return;
    if (dirty && !window.confirm("Discard this draft quote?")) return;
    onDirty(false);
    onClose();
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    setSubmitted(true);
    if (incomplete.length || !expiryDate) return;
    if (templates?.length && !chosenTemplate) {
      setError("Choose a vWork job template before creating the quote.");
      return;
    }
    if (templates === null && !templatesFailed) {
      setError("Wait for the vWork templates to finish loading.");
      return;
    }
    if (state.confirmationRequired && !confirmed) {
      setError("Confirm that you checked Xero before creating another quote.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.createDraftQuote(detail.summary.id, {
        operationId,
        version: detail.summary.version,
        expiryDate,
        lines: lines.map((line) => ({
          description: line.description.trim(),
          quantity: Number(line.quantity),
          unitAmount: Number(line.unitAmount),
        })),
        confirmNoQuoteInXero: state.confirmationRequired && confirmed,
        ...(chosenTemplate ? { vworkTemplateRef: chosenTemplate } : {}),
        ...(lines.some((line) => line.visitId)
          ? {
              preparationEntryIds: [
                ...new Set(lines.flatMap((line) => (line.visitId ? [line.visitId] : []))),
              ],
            }
          : {}),
      });
      onDirty(false);
      onCreated();
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      // After an answer from the server this attempt is settled, so the next one is new. With no
      // answer the same key is kept, so trying again cannot create a second quote.
      if (failure instanceof ApiError && failure.status > 0) {
        setOperationId(crypto.randomUUID());
        onStale();
      }
      setError(apiMessage(failure));
      setBusy(false);
    }
  }

  return (
    <Modal title="Create draft quote" className="request-modal quote-modal" onClose={close}>
      <p className="supporting">The quote is saved in Xero as a draft. It is not sent.</p>
      <dl className="quote-customer">
        <div>
          <dt>Customer</dt>
          <dd>{detail.contact?.name ?? detail.summary.customerName}</dd>
        </div>
        <div>
          <dt>Service request</dt>
          <dd>{detail.summary.reference}</dd>
        </div>
        <div>
          <dt>Site address</dt>
          <dd>{detail.summary.siteAddress || "Not recorded"}</dd>
        </div>
      </dl>
      <form noValidate onSubmit={(event) => void submit(event)}>
        {error ? (
          <p role="alert" className="request-field-error">
            {error}
          </p>
        ) : null}
        {captured && incomplete.length ? (
          <p className="notice warning">
            {incomplete.length === 1 ? "1 line needs" : `${incomplete.length} lines need`} a
            description, quantity or price before the quote can be created.
          </p>
        ) : null}
        {captured > MAX_LINES ? (
          <p className="notice warning">
            The visits recorded more than {MAX_LINES} lines. Only the first {MAX_LINES} are here.
          </p>
        ) : null}
        <h3>Line items</h3>
        <QuoteLineEditor
          lines={lines}
          requirePricing
          submitted={submitted}
          disabled={busy}
          minimum={1}
          taxRate={state.salesTaxRate}
          visitLabel={visitLabel}
          onChange={(next) => edit(() => setLines(next))}
        />
        <h3>vWork job</h3>
        <VworkTemplateSelect
          label="vWork job template"
          value={chosenTemplate}
          templates={templates}
          templatesFailed={templatesFailed}
          disabled={busy}
          invalid={submitted && !!templates?.length && !chosenTemplate}
          help="When the quote is accepted, the vWork job is created from this template with the request details and any visit findings. It is kept in the dashboard and is not added to the Xero quote."
          failedText="Templates could not be loaded. You can still create the quote, but the job may need to be created manually."
          emptyText="No vWork templates are available. You can still create the quote, but the job may need to be created manually. Ask a Director to check the vWork connection and templates."
          onRetryTemplates={() => setTemplateAttempt((attempt) => attempt + 1)}
          onChange={(value) =>
            edit(() => {
              setTemplateRef(value);
            })
          }
        />
        {readiness.length ? (
          <p className="notice warning">
            The vWork job cannot be created automatically until the request has{" "}
            {readiness.map((item) => readinessText[item]).join(" and ")}. Edit the request to add
            it; you can still create the quote.
          </p>
        ) : null}
        <div className="request-field quote-expiry">
          <label htmlFor={`${ids}-expiry`}>Expiry date</label>
          <input
            id={`${ids}-expiry`}
            type="date"
            value={expiryDate}
            aria-invalid={(submitted && !expiryDate) || undefined}
            onChange={(event) => edit(() => setExpiryDate(event.target.value))}
          />
          {submitted && !expiryDate ? (
            <p className="request-field-error">Choose an expiry date.</p>
          ) : null}
        </div>
        {state.confirmationRequired ? (
          <label className="checkbox-label">
            <input
              type="checkbox"
              checked={confirmed}
              onChange={(event) => edit(() => setConfirmed(event.target.checked))}
            />
            I checked Xero and no quote exists for this request
          </label>
        ) : null}
        <div className="action-row quote-footer">
          <Button variant="primary" type="submit" busy={busy}>
            {busy ? "Creating…" : "Create draft quote"}
          </Button>
          <Button variant="tertiary" disabled={busy} onClick={close}>
            Cancel
          </Button>
        </div>
      </form>
    </Modal>
  );
}
