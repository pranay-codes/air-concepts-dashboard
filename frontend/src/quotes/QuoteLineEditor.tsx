import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type TextareaHTMLAttributes,
} from "react";
import { formatMoney } from "../ui/format";
import {
  DESCRIPTION_MAX,
  isBlank,
  lineCents,
  lineProblems,
  MAX_LINES,
  newLine,
  nextKey,
  totals,
  type LineValue,
} from "./lines";
import "./quotes.css";

const money = (cents: number) => formatMoney((cents / 100).toFixed(2), "NZD");

/** Grows with its content so a long specification is readable without scrolling inside the box. */
function Description(props: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const field = useRef<HTMLTextAreaElement>(null);
  useLayoutEffect(() => {
    const element = field.current;
    if (!element) return;
    element.style.height = "auto";
    element.style.height = `${element.scrollHeight + 2}px`;
  }, [props.value]);
  return <textarea ref={field} rows={1} {...props} />;
}

/** The character count is shown from here on; before that it is noise. */
const COUNT_FROM = DESCRIPTION_MAX * 0.9;

/** The secondary actions of one line. Escape and moving focus away close it. */
function LineActions({
  number,
  disabled,
  actions,
}: {
  number: number;
  disabled: boolean;
  actions: { label: string; disabled?: boolean; destructive?: boolean; run(): void }[];
}) {
  const [open, setOpen] = useState(false);
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!open) return;
    const outside = (event: Event) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", outside);
    document.addEventListener("focusin", outside);
    return () => {
      document.removeEventListener("pointerdown", outside);
      document.removeEventListener("focusin", outside);
    };
  }, [open]);
  return (
    <div
      ref={root}
      className="quote-line-menu"
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !open) return;
        // Closes the menu only, not the dialog around the editor.
        event.stopPropagation();
        setOpen(false);
        trigger.current?.focus();
      }}
    >
      <button
        ref={trigger}
        type="button"
        className="quote-line-menu-trigger"
        aria-label={`Actions for line ${number}`}
        aria-expanded={open}
        aria-controls={open ? id : undefined}
        disabled={disabled}
        onClick={() => setOpen(!open)}
      >
        <span aria-hidden="true">⋯</span>
      </button>
      {open ? (
        <div id={id} className="quote-line-menu-items">
          {actions.map((action) => (
            <button
              key={action.label}
              type="button"
              className={action.destructive ? "destructive" : undefined}
              aria-label={`${action.label} line ${number}`}
              disabled={action.disabled}
              onClick={() => {
                setOpen(false);
                trigger.current?.focus();
                action.run();
              }}
            >
              {action.label}
            </button>
          ))}
        </div>
      ) : null}
    </div>
  );
}

/** QP-01: the line items of a quote, shared by the draft quote and the details captured on a visit. */
export function QuoteLineEditor({
  lines,
  onChange,
  requirePricing = false,
  submitted = false,
  disabled = false,
  minimum = 0,
  taxRate,
  visitLabel,
  basis = "EXCLUSIVE",
}: {
  lines: LineValue[];
  onChange(lines: LineValue[]): void;
  requirePricing?: boolean;
  /** Show every problem. Prefilled lines show theirs straight away. */
  submitted?: boolean;
  disabled?: boolean;
  minimum?: number;
  taxRate?: number;
  visitLabel?(visitId: string): string | undefined;
  /** How the quote states its prices; new quotes are priced excluding GST. */
  basis?: "EXCLUSIVE" | "INCLUSIVE" | "NOTAX";
}) {
  const suffix = basis === "EXCLUSIVE" ? " excl. GST" : basis === "INCLUSIVE" ? " incl. GST" : "";
  const ids = useId();
  const sums = totals(lines, taxRate);
  const full = lines.length >= MAX_LINES;
  const refocus = useRef<string | null>(null);
  const change = (key: number, field: "description" | "quantity" | "unitAmount", value: string) =>
    onChange(lines.map((line) => (line.key === key ? { ...line, [field]: value } : line)));
  const move = (index: number, by: -1 | 1) => {
    const next = [...lines];
    [next[index], next[index + by]] = [next[index + by]!, next[index]!];
    refocus.current = `${ids}-description-${lines[index]!.key}`;
    onChange(next);
  };
  const duplicate = (index: number) => {
    const next = [...lines];
    // A copy is a new line: it must not claim the original's identity in Xero.
    const copy: LineValue & { lineItemId?: string } = { ...lines[index]!, key: nextKey(lines) };
    delete copy.lineItemId;
    next.splice(index + 1, 0, copy);
    refocus.current = `${ids}-description-${copy.key}`;
    onChange(next);
  };
  const remove = (index: number) => {
    const next = lines.filter((_, at) => at !== index);
    const neighbour = next[Math.min(index, next.length - 1)];
    refocus.current = neighbour ? `${ids}-description-${neighbour.key}` : `${ids}-add`;
    onChange(next);
  };
  const add = () => {
    const line = newLine(lines);
    refocus.current = `${ids}-description-${line.key}`;
    onChange([...lines, line]);
  };
  // The field to focus once a change to the list has rendered.
  useEffect(() => {
    if (!refocus.current) return;
    document.getElementById(refocus.current)?.focus();
    refocus.current = null;
  }, [lines]);
  const unpriced = lines.filter((line) => !isBlank(line) && lineCents(line) === null).length;

  return (
    <div
      className="quote-editor"
      onKeyDown={(event) => {
        // Enter in a quantity or price must not submit the surrounding form.
        if (event.key === "Enter" && event.target instanceof HTMLInputElement)
          event.preventDefault();
      }}
    >
      {lines.length ? (
        <div className="quote-columns" aria-hidden="true">
          <span>Description</span>
          <span>Quantity</span>
          <span>Unit price{suffix}</span>
          <span>Total{suffix}</span>
        </div>
      ) : (
        <p className="quote-empty">No quote items added.</p>
      )}
      {lines.map((line, index) => {
        const show = submitted || !!line.visitId;
        const problems = lineProblems(line, requirePricing);
        const long = line.description.trim().length > DESCRIPTION_MAX;
        const description = show || long ? problems.description : null;
        const counted = line.description.length >= COUNT_FROM;
        const id = (name: string) => `${ids}-${name}-${line.key}`;
        const cents = lineCents(line);
        const from = line.visitId ? visitLabel?.(line.visitId) : undefined;
        const number = <span className="visually-hidden"> (line {index + 1})</span>;
        const describedBy =
          [counted ? id("count") : "", description ? `${id("description")}-error` : ""]
            .filter(Boolean)
            .join(" ") || undefined;
        const amount = (name: "quantity" | "unitAmount", label: string) => {
          const problem = show || line[name].trim() ? problems[name] : null;
          return (
            <div className={`quote-field quote-${name}`}>
              <label htmlFor={id(name)}>
                {label}
                {number}
              </label>
              <input
                id={id(name)}
                inputMode="decimal"
                disabled={disabled}
                value={line[name]}
                aria-invalid={problem ? true : undefined}
                aria-describedby={problem ? `${id(name)}-error` : undefined}
                onChange={(event) => change(line.key, name, event.target.value)}
              />
              {problem ? (
                <p id={`${id(name)}-error`} className="quote-error">
                  {problem}
                </p>
              ) : null}
            </div>
          );
        };
        return (
          <fieldset key={line.key} className="quote-line">
            <legend className="visually-hidden">
              Line {index + 1}
              {from ? ` · ${from}` : ""}
            </legend>
            <div className="quote-line-grid">
              <p className="quote-line-title" aria-hidden="true">
                Line {index + 1}
              </p>
              {from ? (
                <p className="supporting quote-line-from" aria-hidden="true">
                  {from}
                </p>
              ) : null}
              <div className="quote-field quote-description">
                <label htmlFor={id("description")}>
                  Description
                  {number}
                </label>
                <Description
                  id={id("description")}
                  disabled={disabled}
                  data-autofocus={index === 0 || undefined}
                  value={line.description}
                  aria-invalid={description ? true : undefined}
                  aria-describedby={describedBy}
                  onChange={(event) => change(line.key, "description", event.target.value)}
                />
                {counted ? (
                  <span id={id("count")} className="supporting quote-count">
                    {line.description.length.toLocaleString("en-NZ")} of{" "}
                    {DESCRIPTION_MAX.toLocaleString("en-NZ")} characters
                  </span>
                ) : null}
                {description ? (
                  <p id={`${id("description")}-error`} className="quote-error">
                    {description}
                  </p>
                ) : null}
              </div>
              {amount("quantity", "Quantity")}
              {amount("unitAmount", `Unit price${suffix}`)}
              <p className="quote-line-total">
                <span className="supporting">Line total{suffix}</span>
                <strong>{cents === null ? "Not yet priced" : money(cents)}</strong>
              </p>
              <LineActions
                number={index + 1}
                disabled={disabled}
                actions={[
                  { label: "Move up", disabled: index === 0, run: () => move(index, -1) },
                  {
                    label: "Move down",
                    disabled: index === lines.length - 1,
                    run: () => move(index, 1),
                  },
                  { label: "Duplicate", disabled: full, run: () => duplicate(index) },
                  ...(lines.length > minimum
                    ? [{ label: "Remove", destructive: true, run: () => remove(index) }]
                    : []),
                ]}
              />
            </div>
          </fieldset>
        );
      })}
      <button
        id={`${ids}-add`}
        type="button"
        className="quote-add"
        disabled={disabled || full}
        onClick={add}
      >
        <span aria-hidden="true">+ </span>Add line item
      </button>
      {lines.length ? (
        <div className="quote-totals">
          <p>
            <strong>
              {unpriced ? "Priced items subtotal" : "Subtotal"}
              {suffix}: {money(sums.subtotal)}
            </strong>
            {taxRate === undefined && basis === "EXCLUSIVE" ? (
              <span className="supporting"> Xero adds GST.</span>
            ) : null}
          </p>
          {unpriced ? (
            <p className="quote-unpriced">
              {unpriced === 1 ? "1 item is" : `${unpriced} items are`} not yet priced and not
              included.
            </p>
          ) : null}
          {taxRate !== undefined ? (
            <>
              <p>
                GST ({taxRate}%): {money(sums.tax)}
              </p>
              <p className="quote-total">
                <strong>Total incl. GST: {money(sums.total)}</strong>
              </p>
            </>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}
