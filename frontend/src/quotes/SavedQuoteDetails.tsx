import { useState } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import { formatMoney } from "../ui/format";
import { QuoteLineEditor } from "./QuoteLineEditor";
import {
  fromSaved,
  hasProblems,
  lineCents,
  toDrafts,
  type LineValue,
  type QuoteLineDraft,
} from "./lines";
import "./quotes.css";

export type QuotePreparation = {
  entryId: string;
  visitStartsAt: string;
  lines: QuoteLineDraft[];
  version: number;
  updatedAt?: string | null;
  /** QV-05: a live quote exists, so these details are no longer edited. */
  quoted?: boolean;
  quoteItemId?: string | null;
  quoteNumber?: string | null;
};

/** QP-03: what one visit recorded, with editing for people allowed to. Saving never writes to Xero. */
export function SavedQuoteDetails({
  value,
  canEdit,
  onSave,
  onSaved,
  onDirty,
  onAccessDenied,
}: {
  value: QuotePreparation;
  canEdit: boolean;
  onSave(version: number, lines: QuoteLineDraft[]): Promise<QuotePreparation>;
  onSaved?(): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  const [saved, setSaved] = useState(value);
  const [lines, setLines] = useState<LineValue[] | null>(null);
  const [submitted, setSubmitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  // A newer server copy replaces what is shown, but never what is being typed.
  const current = value.version > saved.version ? value : saved;

  function stop() {
    setLines(null);
    setError("");
    setSubmitted(false);
    onDirty(false);
  }

  async function save() {
    if (!lines || busy) return;
    setSubmitted(true);
    if (hasProblems(lines, false)) return;
    setBusy(true);
    setError("");
    try {
      setSaved(await onSave(current.version, toDrafts(lines)));
      stop();
      onSaved?.();
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  if (lines)
    return (
      <div>
        {error ? (
          <p role="alert" className="quote-error">
            {error}
          </p>
        ) : null}
        <QuoteLineEditor
          lines={lines}
          submitted={submitted}
          disabled={busy}
          onChange={(next) => {
            setLines(next);
            onDirty(true);
          }}
        />
        <p className="supporting">Saving here does not change a quote already in Xero.</p>
        <div className="quote-actions">
          <button type="button" className="primary" disabled={busy} onClick={() => void save()}>
            {busy ? "Saving…" : "Save quote details"}
          </button>
          <button type="button" disabled={busy} onClick={stop}>
            Cancel editing
          </button>
        </div>
      </div>
    );

  return (
    <div>
      {current.lines.length ? (
        <ol className="quote-saved">
          {current.lines.map((line, index) => {
            const cents = lineCents(fromSaved([line])[0]!);
            return (
              <li key={index}>
                <p className="quote-saved-text">{line.description}</p>
                <span className="supporting">
                  Quantity {line.quantity ?? "not set"} ·{" "}
                  {line.unitAmount == null
                    ? "price not set"
                    : `${formatMoney(line.unitAmount.toFixed(2), "NZD")} excl. GST each`}
                  {cents === null ? "" : ` · ${formatMoney((cents / 100).toFixed(2), "NZD")}`}
                </span>
              </li>
            );
          })}
        </ol>
      ) : (
        <p className="supporting">No quote lines recorded.</p>
      )}
      {canEdit ? (
        <button type="button" onClick={() => setLines(fromSaved(current.lines))}>
          Edit quote details
        </button>
      ) : null}
    </div>
  );
}
