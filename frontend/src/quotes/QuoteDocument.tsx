import { useCallback, useContext, useEffect, useId, useRef, useState, type FormEvent } from "react";
import { ApiError, apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { InvoiceLink } from "../invoices/InvoiceLink";
import { useResource } from "../api/useResource";
import { dateLabel, localInput } from "../scheduling/calendarModel";
import { RequestNavigationContext } from "../servicerequests/navigation";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Failure, Loading } from "../ui/Feedback";
import { formatDate, formatFetchTime, formatMoney } from "../ui/format";
import { linesNotOnQuote, type EditLine, type QuoteDocumentData } from "./document";
import { QuoteLineEditor } from "./QuoteLineEditor";
import { fromSaved, hasProblems, isBlank, newLine, nextKey, MAX_LINES } from "./lines";
import "./quotes.css";

type Draft = { lines: EditLine[]; expiryDate: string; revision: string; operationId: string };

const sentence = (value: string) => value.charAt(0) + value.slice(1).toLowerCase();
const amount = (value: number | null | undefined, currency: string | null | undefined) =>
  value === null || value === undefined
    ? "Not priced"
    : formatMoney(value.toFixed(2), currency ?? "NZD");

/**
 * QV-03 and QV-04: the quote itself, read from Xero. Read-only until Edit is chosen; a failed save keeps
 * everything typed, and nothing is written except by Save.
 */
export function QuoteDocument({
  api,
  entityId,
  itemId,
  subject,
  startEditing = false,
  onDirty,
  onSaved,
  onAccessDenied,
}: {
  api: DashboardApi;
  entityId: string;
  itemId: string;
  /** Who is reading, so one person's copy is never shown to another. */
  subject: string;
  startEditing?: boolean;
  onDirty(value: boolean): void;
  onSaved(): void;
  onAccessDenied(): void;
}) {
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.quoteDocument(entityId, itemId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, itemId, onAccessDenied],
  );
  const resource = useResource(`quote-document:${subject}:${entityId}:${itemId}`, load);
  const [draft, setDraft] = useState<Draft | null>(null);
  const editing = draft !== null;
  // Never reload underneath what is being typed.
  useRefreshOnSync(() => {
    if (!editing) resource.revalidate();
  }, entityId);
  const [saved, setSaved] = useState<QuoteDocumentData | null>(null);
  // The answer to a save stands until a read that is at least as new replaces it.
  const current =
    saved && saved.itemId === itemId && !(resource.data && resource.data.revision >= saved.revision)
      ? saved
      : resource.data;

  return (
    <section className="card quote-document" aria-labelledby="quote-document-title">
      <h2 id="quote-document-title">Quote details</h2>
      {resource.status === "loading" ? <Loading label="Reading the quote from Xero…" /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry quote details" />
      ) : null}
      {current ? (
        <Content
          api={api}
          entityId={entityId}
          itemId={itemId}
          value={current}
          startEditing={startEditing}
          draft={draft}
          setDraft={setDraft}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
          onReload={() => {
            setSaved(null);
            resource.refresh();
          }}
          onSaved={(next) => {
            setSaved(next);
            resource.revalidate();
            onSaved();
          }}
        />
      ) : null}
    </section>
  );
}

function Content({
  api,
  entityId,
  itemId,
  value,
  startEditing,
  draft,
  setDraft,
  onDirty,
  onSaved,
  onReload,
  onAccessDenied,
}: {
  api: DashboardApi;
  entityId: string;
  itemId: string;
  value: QuoteDocumentData;
  startEditing: boolean;
  draft: Draft | null;
  setDraft(next: Draft | null): void;
  onDirty(value: boolean): void;
  onSaved(next: QuoteDocumentData): void;
  onReload(): void;
  onAccessDenied(): void;
}) {
  const expiryId = useId();
  const navigation = useContext(RequestNavigationContext);
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [stale, setStale] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [message, setMessage] = useState("");
  const extra = linesNotOnQuote(value);
  const basis = value.lineAmountTypes ?? "EXCLUSIVE";

  function begin(add: boolean) {
    let lines: EditLine[] = value.lines.map((line, index) => ({
      ...fromSaved([line], index + 1)[0]!,
      ...(line.lineItemId ? { lineItemId: line.lineItemId } : {}),
    }));
    if (add) lines = [...lines, ...fromSaved(extra, nextKey(lines))].slice(0, MAX_LINES);
    if (!lines.length) lines = [newLine([])];
    setError("");
    setStale(false);
    setSubmitted(false);
    setMessage("");
    setDirty(add);
    onDirty(add);
    setDraft({
      lines,
      expiryDate: value.expiryDate ?? "",
      revision: value.revision,
      operationId: crypto.randomUUID(),
    });
  }

  // Arriving from "Edit" on the service request opens the editor, once.
  const arrive = useRef(startEditing);
  const open = useRef(begin);
  useEffect(() => {
    open.current = begin;
  });
  useEffect(() => {
    if (!arrive.current) return;
    arrive.current = false;
    if (value.editable) open.current(false);
  }, [value.editable]);

  function change(next: Partial<Draft>) {
    setDraft({ ...draft!, ...next });
    setDirty(true);
    onDirty(true);
    setError("");
  }
  function stop() {
    setDraft(null);
    setDirty(false);
    onDirty(false);
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (!draft || busy) return;
    setSubmitted(true);
    const lines = draft.lines.filter((line) => !isBlank(line));
    if (hasProblems(draft.lines, false) || !draft.expiryDate) return;
    if (!lines.length) {
      setError("A quote needs at least one line.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const next = await api.saveQuoteDocument(entityId, itemId, {
        operationId: draft.operationId,
        revision: draft.revision,
        expiryDate: draft.expiryDate,
        lines: lines.map((line) => ({
          ...(line.lineItemId ? { lineItemId: line.lineItemId } : {}),
          description: line.description.trim(),
          quantity: line.quantity.trim() ? Number(line.quantity) : null,
          unitAmount: line.unitAmount.trim() ? Number(line.unitAmount) : null,
        })),
      });
      stop();
      setMessage("Quote saved in Xero.");
      onSaved(next);
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      if (failure instanceof ApiError) {
        // An answer settles this attempt. With no answer the same key is kept.
        if (failure.status > 0) setDraft({ ...draft, operationId: crypto.randomUUID() });
        setStale(["QUOTE_CHANGED_IN_XERO", "XERO_QUOTE_UPDATE_UNKNOWN"].includes(failure.code));
      }
      setError(apiMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  const addresses = [
    ["Billing address", value.billingAddress],
    ["Street address", value.streetAddress],
    ["Site address", value.siteAddress],
  ].filter((entry): entry is [string, string] => !!entry[1]);

  return (
    <>
      {message ? (
        <p role="status" className="notice success">
          {message}
        </p>
      ) : null}
      <dl className="quote-customer">
        <div>
          <dt>Customer</dt>
          <dd>{value.customerName ?? "Not recorded"}</dd>
        </div>
        {addresses.map(([label, address]) => (
          <div key={label}>
            <dt>{label}</dt>
            <dd>{address}</dd>
          </div>
        ))}
        <div>
          <dt>Quote date</dt>
          <dd>{formatDate(value.date ?? null)}</dd>
        </div>
        {draft ? null : (
          <div>
            <dt>Expiry date</dt>
            <dd>{formatDate(value.expiryDate ?? null)}</dd>
          </div>
        )}
        {value.invoice ? (
          <div>
            <dt>Invoice</dt>
            <dd>
              {value.invoice.number ? (
                <InvoiceLink
                  entityId={entityId}
                  invoiceId={value.invoice.id}
                  number={value.invoice.number}
                />
              ) : (
                "Created"
              )}
              {value.invoice.status ? ` · ${sentence(value.invoice.status)}` : ""}
            </dd>
          </div>
        ) : null}
      </dl>
      {value.addressesUnavailable ? (
        <p className="supporting">Contact addresses could not be read from Xero.</p>
      ) : null}
      {value.appointments.length ? (
        <>
          <h3>Appointments</h3>
          <ul className="quote-links">
            {value.appointments.map((visit) => (
              <li key={visit.id}>
                {navigation?.openSchedule ? (
                  <button
                    type="button"
                    className="text-button"
                    onClick={() => navigation.openSchedule!(entityId, visit.id)}
                  >
                    {formatFetchTime(visit.startsAt)}
                  </button>
                ) : (
                  formatFetchTime(visit.startsAt)
                )}{" "}
                <span className="supporting">
                  {visit.kind === "QUOTING" ? "Assessment visit" : "Work period"}
                </span>
              </li>
            ))}
          </ul>
        </>
      ) : null}

      <h3>Line items</h3>
      {draft ? (
        <form noValidate onSubmit={(event) => void save(event)}>
          <QuoteLineEditor
            lines={draft.lines}
            basis={basis}
            submitted={submitted}
            disabled={busy}
            minimum={1}
            onChange={(lines) => change({ lines })}
          />
          <div className="request-field quote-expiry">
            <label htmlFor={expiryId}>Expiry date</label>
            <input
              id={expiryId}
              type="date"
              value={draft.expiryDate}
              disabled={busy}
              aria-invalid={(submitted && !draft.expiryDate) || undefined}
              onChange={(event) => change({ expiryDate: event.target.value })}
            />
            {submitted && !draft.expiryDate ? (
              <p className="quote-error">Choose an expiry date.</p>
            ) : null}
          </div>
          {error ? (
            <p role="alert" className="notice error">
              {error}
            </p>
          ) : null}
          <p className="supporting">Saving updates this draft quote in Xero. It is not sent.</p>
          <div className="quote-actions">
            <button type="submit" className="primary" disabled={busy}>
              {busy ? "Saving…" : "Save quote"}
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => {
                if (dirty && !window.confirm("Discard your changes to this quote?")) return;
                stop();
              }}
            >
              Cancel
            </button>
            {stale ? (
              <button
                type="button"
                disabled={busy}
                onClick={() => {
                  if (!window.confirm("Reload from Xero and discard your changes?")) return;
                  stop();
                  onReload();
                }}
              >
                Reload quote
              </button>
            ) : null}
          </div>
        </form>
      ) : (
        <>
          {value.lines.length ? (
            <ol className="quote-saved">
              {value.lines.map((line, index) => (
                <li key={line.lineItemId ?? index}>
                  <p className="quote-saved-text">{line.description}</p>
                  <span className="supporting">
                    {line.quantity == null && line.unitAmount == null
                      ? "Not priced"
                      : `Quantity ${line.quantity ?? "not set"} · ${
                          line.unitAmount == null
                            ? "price not set"
                            : `${amount(line.unitAmount, value.currency)} each`
                        }`}
                  </span>
                  {line.lineAmount == null ? null : (
                    <strong className="money">{amount(line.lineAmount, value.currency)}</strong>
                  )}
                </li>
              ))}
            </ol>
          ) : (
            <p className="supporting">This quote has no line items.</p>
          )}
          <div className="quote-totals">
            <p>
              {basis === "INCLUSIVE" ? "Subtotal" : "Subtotal excl. GST"}:{" "}
              {amount(value.subTotal, value.currency)}
            </p>
            <p>GST: {amount(value.totalTax, value.currency)}</p>
            <p className="quote-total">
              <strong>Total: {amount(value.total, value.currency)}</strong>
            </p>
          </div>
          {value.editable ? (
            <div className="quote-actions">
              <button type="button" className="primary" onClick={() => begin(false)}>
                Edit quote
              </button>
            </div>
          ) : value.blockedReason ? (
            <p className="supporting">{value.blockedReason}</p>
          ) : null}
          {extra.length ? (
            <section aria-label="Visit lines not on this quote" className="quote-extra">
              <h3>Recorded on visits, not on this quote</h3>
              <ul className="quote-saved">
                {extra.map((line, index) => (
                  <li key={index}>
                    <p className="quote-saved-text">{line.description}</p>
                    <span className="supporting">
                      Quantity {line.quantity ?? "not set"} ·{" "}
                      {line.unitAmount == null
                        ? "price not set"
                        : `${amount(line.unitAmount, value.currency)} excl. GST each`}
                    </span>
                  </li>
                ))}
              </ul>
              {value.editable ? (
                <button type="button" onClick={() => begin(true)}>
                  Add to quote
                </button>
              ) : null}
            </section>
          ) : null}
        </>
      )}
      {value.visits.length && !extra.length ? (
        <p className="supporting">
          All lines recorded on visits (
          {value.visits
            .map((visit) => dateLabel(localInput(visit.visitStartsAt).slice(0, 10)))
            .join(", ")}
          ) are on this quote.
        </p>
      ) : null}
    </>
  );
}
