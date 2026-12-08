import { useCallback, useId, useState, type FormEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { formatDate, formatMoney } from "../ui/format";
import { Modal } from "../ui/Modal";

export function LinkInvoiceDialog({
  api,
  entityId,
  scope,
  busy,
  error,
  onClose,
  onSelect,
  onAccessDenied,
}: {
  api: DashboardApi;
  entityId: string;
  scope: string;
  busy: boolean;
  error: unknown;
  onClose(): void;
  onSelect(id: string): void;
  onAccessDenied(): void;
}) {
  const id = useId();
  const [input, setInput] = useState("");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(1);
  const [selected, setSelected] = useState<string | null>(null);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.invoices(entityId, { type: "ACCREC", search, page, pageSize: 25 }, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, search, page, onAccessDenied],
  );
  const results = useResource(JSON.stringify([scope, "link-invoices", search, page]), load);
  const available =
    results.data?.items.filter(
      (item) => !item.linkedJob && item.status !== "VOIDED" && item.status !== "DELETED",
    ) ?? [];
  function searchInvoices(event: FormEvent) {
    event.preventDefault();
    setSelected(null);
    setPage(1);
    setSearch(input.trim());
  }
  function goTo(next: number) {
    setSelected(null);
    setPage(next);
  }
  return (
    <Modal title="Link an existing invoice" onClose={() => !busy && onClose()}>
      <form onSubmit={searchInvoices}>
        <div className="field">
          <label htmlFor={id}>Invoice number</label>
          <input
            id={id}
            data-autofocus
            value={input}
            maxLength={200}
            onChange={(event) => setInput(event.target.value)}
          />
        </div>
        <button type="submit" disabled={busy}>
          Search
        </button>
      </form>
      <p className="supporting">
        Select an unlinked sales invoice from this entity. Clear the search to browse all invoices.
      </p>
      {results.status === "loading" ? <Loading label="Loading invoices…" /> : null}
      {results.status === "error" ? (
        <Failure error={results.error} onRetry={results.refresh} label="Retry invoices" />
      ) : null}
      {results.data ? (
        <>
          <div aria-live="polite">
            {available.length ? (
              <fieldset>
                <legend>Available invoices on this page</legend>
                {available.map((item) => (
                  <label
                    key={item.id}
                    style={{ display: "flex", alignItems: "center", gap: "12px", padding: "8px 0" }}
                  >
                    <input
                      type="radio"
                      style={{ width: "1rem", minHeight: "1rem", flexShrink: 0 }}
                      name={`${id}-invoice`}
                      checked={selected === item.id}
                      onChange={() => setSelected(item.id)}
                    />
                    <span>
                      <strong>{item.number || "Invoice number not recorded"}</strong> ·{" "}
                      {item.contact || "Contact not recorded"} · {item.status} ·{" "}
                      {formatDate(item.date)} · {formatMoney(item.total, item.currency)}
                    </span>
                  </label>
                ))}
              </fieldset>
            ) : (
              <p>No unlinked invoices on this page{search ? " matching this search" : ""}.</p>
            )}
          </div>
          <div className="dialog-actions">
            <button type="button" disabled={page <= 1 || busy} onClick={() => goTo(page - 1)}>
              Previous page
            </button>
            <span>
              Page {page} of {Math.max(1, results.data.pageCount)}
            </span>
            <button
              type="button"
              disabled={page >= results.data.pageCount || busy}
              onClick={() => goTo(page + 1)}
            >
              Next page
            </button>
          </div>
        </>
      ) : null}
      {error ? <Failure error={error} /> : null}
      <div className="dialog-actions">
        <button
          type="button"
          className="primary"
          disabled={!selected || busy || !results.data}
          onClick={() => selected && onSelect(selected)}
        >
          {busy ? "Linking…" : "Link invoice"}
        </button>
        <button type="button" disabled={busy} onClick={onClose}>
          Cancel
        </button>
      </div>
    </Modal>
  );
}
