import { Button } from "../ui/Action";
import { useCallback, useEffect, useId, useState, type KeyboardEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { Invoice } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import { formatDate, formatMoney } from "../ui/format";
import { Modal } from "../ui/Modal";
import "./link-invoice.css";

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
  const [selected, setSelected] = useState<Invoice | null>(null);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  useEffect(() => {
    const timer = window.setTimeout(() => setSearch(input.trim()), 300);
    return () => window.clearTimeout(timer);
  }, [input]);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        const invoices: Invoice[] = [];
        let page = 1;
        let pages: number;
        do {
          const result = await api.invoices(
            entityId,
            { type: "ACCREC", search, page, pageSize: 100 },
            signal,
          );
          invoices.push(
            ...result.items.filter(
              (item) => !item.linkedJob && item.status !== "VOIDED" && item.status !== "DELETED",
            ),
          );
          pages = result.pageCount;
          page += 1;
        } while (page <= pages && !signal.aborted);
        return invoices.sort(
          (a, b) =>
            Number(b.number?.toLocaleLowerCase() === search.toLocaleLowerCase()) -
            Number(a.number?.toLocaleLowerCase() === search.toLocaleLowerCase()),
        );
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, search, onAccessDenied],
  );
  const ready = !!search && input.trim() === search && !selected;
  const results = useResource(JSON.stringify([scope, "invoice-autocomplete", search]), load, ready);
  const options = ready ? (results.data ?? []) : [];
  const expanded = open && ready && results.status === "success" && options.length > 0;
  useEffect(() => {
    if (expanded && active >= 0)
      document.getElementById(`${id}-option-${active}`)?.scrollIntoView?.({ block: "nearest" });
  }, [active, expanded, id]);
  function choose(item: Invoice) {
    setSelected(item);
    setInput(item.number || "");
    setOpen(false);
    setActive(-1);
  }
  function keyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === "Escape" && open) {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
      setActive(-1);
    } else if (event.key === "ArrowDown" && options.length) {
      event.preventDefault();
      setOpen(true);
      setActive((value) => Math.min(value + 1, options.length - 1));
    } else if (event.key === "ArrowUp" && options.length) {
      event.preventDefault();
      setOpen(true);
      setActive((value) => (value <= 0 ? 0 : value - 1));
    } else if (event.key === "Enter" && expanded && active >= 0) {
      event.preventDefault();
      choose(options[active]!);
    }
  }
  const details = (item: Invoice) => (
    <>
      <strong>{item.number || "Invoice number not recorded"}</strong>
      <span>
        {item.contact || "Contact not recorded"} ·{" "}
        {item.status.toLowerCase().replace(/^./, (letter) => letter.toUpperCase())} ·{" "}
        {formatDate(item.date)} · {formatMoney(item.total, item.currency)}
      </span>
    </>
  );
  return (
    <Modal title="Link an existing invoice" onClose={() => !busy && onClose()}>
      <div className="invoice-autocomplete">
        <div className="field">
          <label htmlFor={id}>Invoice number</label>
          <input
            id={id}
            data-autofocus
            role="combobox"
            autoComplete="off"
            aria-autocomplete="list"
            aria-expanded={expanded}
            aria-controls={expanded ? `${id}-list` : undefined}
            aria-activedescendant={expanded && active >= 0 ? `${id}-option-${active}` : undefined}
            value={input}
            maxLength={200}
            disabled={busy}
            onChange={(event) => {
              setInput(event.target.value);
              setSelected(null);
              setOpen(true);
              setActive(-1);
            }}
            onFocus={() => {
              if (!selected) setOpen(true);
            }}
            onBlur={() => setOpen(false)}
            onKeyDown={keyDown}
          />
        </div>
        {expanded ? (
          <ul
            id={`${id}-list`}
            className="invoice-suggestions"
            role="listbox"
            aria-label="Matching unlinked invoices"
          >
            {options.map((item, index) => (
              <li
                id={`${id}-option-${index}`}
                key={item.id}
                role="option"
                aria-selected={index === active}
                onMouseDown={(event) => event.preventDefault()}
                onMouseEnter={() => setActive(index)}
                onClick={() => choose(item)}
              >
                {details(item)}
              </li>
            ))}
          </ul>
        ) : null}
        <div role="status" aria-live="polite" className="supporting">
          {!selected && input.trim() && (input.trim() !== search || results.status === "loading")
            ? "Searching invoices…"
            : null}
          {open && ready && results.status === "success" && !options.length
            ? "No unlinked invoices match this search."
            : null}
        </div>
        {ready && results.status === "error" ? (
          <Failure error={results.error} onRetry={results.refresh} label="Retry search" />
        ) : null}
      </div>
      {selected ? (
        <div className="invoice-selection">{details(selected)}</div>
      ) : (
        <p className="supporting">Enter an invoice number to find an unlinked sales invoice.</p>
      )}
      {error ? <Failure error={error} /> : null}
      <div className="dialog-actions">
        <Button
          variant="primary"
          disabled={!selected || busy}
          onClick={() => selected && onSelect(selected.id)}
        >
          {busy ? "Linking…" : "Link invoice"}
        </Button>
        <Button variant="tertiary" disabled={busy} onClick={onClose}>
          Cancel
        </Button>
      </div>
    </Modal>
  );
}
