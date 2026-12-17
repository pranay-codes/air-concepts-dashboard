import { useId, useState, type FormEvent } from "react";
import { ApiError, apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { Modal } from "../ui/Modal";
import { formatMoney } from "../ui/format";
import type { RequestDetail } from "./contracts";

const attemptProblems: Record<string, string> = {
  XERO_QUOTE_REJECTED: "Xero rejected the quote.",
  XERO_ACCESS_REJECTED: "Xero refused access.",
  XERO_RATE_LIMITED: "Xero was busy.",
  XERO_CONNECTION_UNAVAILABLE: "Xero was not connected.",
  FINANCIAL_ADMIN_NOT_CONFIGURED: "No Financial Admin is set for this organisation.",
  QUOTE_DETAILS_REQUIRE_REVIEW: "The customer or request details need checking.",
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
          <button
            type="button"
            disabled={!!state.blockedReason}
            aria-describedby={state.blockedReason ? reason : undefined}
            onClick={() => setOpen(true)}
          >
            Create draft quote
          </button>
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

type Line = { key: number; description: string; quantity: string; unitAmount: string };
const emptyLine = (key: number): Line => ({ key, description: "", quantity: "1", unitAmount: "" });
const quantityPattern = /^\d{1,7}(\.\d{1,4})?$/;
const pricePattern = /^\d{1,10}(\.\d{1,2})?$/;

function problems(line: Line) {
  return {
    description: line.description.trim() ? null : "Enter a description.",
    quantity:
      quantityPattern.test(line.quantity.trim()) && Number(line.quantity) > 0
        ? null
        : "Enter a quantity above 0, with up to 4 decimals.",
    unitAmount: pricePattern.test(line.unitAmount.trim())
      ? null
      : "Enter a price of 0 or more, with up to 2 decimals.",
  };
}

function DraftQuoteDialog({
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
  const [lines, setLines] = useState<Line[]>([emptyLine(1)]);
  const [expiryDate, setExpiryDate] = useState(state.defaultExpiryDate);
  const [confirmed, setConfirmed] = useState(false);
  const [operationId, setOperationId] = useState(() => crypto.randomUUID());
  const [dirty, setDirty] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const subtotal = lines.reduce(
    (total, line) => total + (Number(line.quantity) || 0) * (Number(line.unitAmount) || 0),
    0,
  );

  function edit(update: () => void) {
    update();
    setError("");
    setDirty(true);
    onDirty(true);
  }
  const change = (key: number, field: keyof Line, value: string) =>
    edit(() => setLines((all) => all.map((l) => (l.key === key ? { ...l, [field]: value } : l))));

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
    const invalid = lines.some((line) => Object.values(problems(line)).some(Boolean));
    if (invalid || !expiryDate) return;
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

  const field = (line: Line, index: number, name: "quantity" | "unitAmount", label: string) => {
    const problem = submitted ? problems(line)[name] : null;
    const id = `${ids}-${name}-${line.key}`;
    return (
      <div className="request-field">
        <label htmlFor={id}>
          {label}
          <span className="visually-hidden"> (line {index + 1})</span>
        </label>
        <input
          id={id}
          inputMode="decimal"
          value={line[name]}
          aria-invalid={problem ? true : undefined}
          aria-describedby={problem ? `${id}-error` : undefined}
          onChange={(event) => change(line.key, name, event.target.value)}
        />
        {problem ? (
          <p id={`${id}-error`} className="request-field-error">
            {problem}
          </p>
        ) : null}
      </div>
    );
  };

  return (
    <Modal title="Create draft quote" className="request-modal" onClose={close}>
      <p className="supporting">
        {detail.summary.reference} · {detail.contact?.name ?? detail.summary.customerName}. The
        quote is saved in Xero as a draft. It is not sent.
      </p>
      <form noValidate onSubmit={(event) => void submit(event)}>
        {error ? (
          <p role="alert" className="request-field-error">
            {error}
          </p>
        ) : null}
        {lines.map((line, index) => {
          const problem = submitted ? problems(line).description : null;
          const id = `${ids}-description-${line.key}`;
          return (
            <fieldset key={line.key} className="request-quote-line">
              <legend>Line {index + 1}</legend>
              <div className="request-field">
                <label htmlFor={id}>
                  Description<span className="visually-hidden"> (line {index + 1})</span>
                </label>
                <textarea
                  id={id}
                  rows={2}
                  maxLength={4000}
                  data-autofocus={index === 0 || undefined}
                  value={line.description}
                  aria-invalid={problem ? true : undefined}
                  aria-describedby={problem ? `${id}-error` : undefined}
                  onChange={(event) => change(line.key, "description", event.target.value)}
                />
                {problem ? (
                  <p id={`${id}-error`} className="request-field-error">
                    {problem}
                  </p>
                ) : null}
              </div>
              <div className="request-quote-amounts">
                {field(line, index, "quantity", "Quantity")}
                {field(line, index, "unitAmount", "Unit price excl. GST")}
              </div>
              {lines.length > 1 ? (
                <button
                  type="button"
                  className="text-button"
                  disabled={busy}
                  onClick={() =>
                    edit(() => setLines((all) => all.filter((l) => l.key !== line.key)))
                  }
                >
                  Remove line {index + 1}
                </button>
              ) : null}
            </fieldset>
          );
        })}
        <button
          type="button"
          disabled={busy || lines.length >= 50}
          onClick={() =>
            edit(() => setLines((all) => [...all, emptyLine(all[all.length - 1]!.key + 1)]))
          }
        >
          Add line
        </button>
        <p className="request-quote-subtotal">
          <strong>Subtotal excl. GST: {formatMoney(subtotal.toFixed(2), "NZD")}</strong>
          <span className="supporting"> Xero adds GST.</span>
        </p>
        <div className="request-field">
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
        <div className="action-row">
          <button type="submit" className="primary" disabled={busy}>
            {busy ? "Creating…" : "Create draft quote"}
          </button>
          <button type="button" disabled={busy} onClick={close}>
            Cancel
          </button>
        </div>
      </form>
    </Modal>
  );
}
