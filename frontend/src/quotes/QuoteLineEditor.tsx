import { useId, useLayoutEffect, useRef, type TextareaHTMLAttributes } from "react";
import { formatMoney } from "../ui/format";
import {
  DESCRIPTION_MAX,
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
  return <textarea ref={field} rows={4} {...props} />;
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
  const change = (key: number, field: "description" | "quantity" | "unitAmount", value: string) =>
    onChange(lines.map((line) => (line.key === key ? { ...line, [field]: value } : line)));
  const move = (index: number, by: -1 | 1) => {
    const next = [...lines];
    [next[index], next[index + by]] = [next[index + by]!, next[index]!];
    onChange(next);
  };

  return (
    <div
      className="quote-editor"
      onKeyDown={(event) => {
        // Enter in a quantity or price must not submit the surrounding form.
        if (event.key === "Enter" && event.target instanceof HTMLInputElement)
          event.preventDefault();
      }}
    >
      {lines.map((line, index) => {
        const show = submitted || !!line.visitId;
        const problems = lineProblems(line, requirePricing);
        const long = line.description.trim().length > DESCRIPTION_MAX;
        const description = show || long ? problems.description : null;
        const id = (name: string) => `${ids}-${name}-${line.key}`;
        const cents = lineCents(line);
        const from = line.visitId ? visitLabel?.(line.visitId) : undefined;
        const number = <span className="visually-hidden"> (line {index + 1})</span>;
        const amount = (name: "quantity" | "unitAmount", label: string) => {
          const problem = show || line[name].trim() ? problems[name] : null;
          return (
            <div className="quote-field">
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
            <legend>
              Line {index + 1}
              {from ? <span className="supporting"> · {from}</span> : null}
            </legend>
            <div className="quote-field">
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
                aria-describedby={`${id("count")}${description ? ` ${id("description")}-error` : ""}`}
                onChange={(event) => change(line.key, "description", event.target.value)}
              />
              <span id={id("count")} className="supporting quote-count">
                {line.description.length.toLocaleString("en-NZ")} of{" "}
                {DESCRIPTION_MAX.toLocaleString("en-NZ")} characters
              </span>
              {description ? (
                <p id={`${id("description")}-error`} className="quote-error">
                  {description}
                </p>
              ) : null}
            </div>
            <div className="quote-amounts">
              {amount("quantity", "Quantity")}
              {amount("unitAmount", `Unit price${suffix}`)}
              <p className="quote-line-total">
                <span className="supporting">Line total{suffix}</span>
                <strong>{cents === null ? "Not yet priced" : money(cents)}</strong>
              </p>
            </div>
            <div className="quote-line-actions">
              <button
                type="button"
                className="text-button"
                disabled={disabled || index === 0}
                onClick={() => move(index, -1)}

                aria-label={`Move up line ${index + 1}`}
              >
                Move up
              </button>
              <button
                type="button"
                className="text-button"
                disabled={disabled || index === lines.length - 1}
                onClick={() => move(index, 1)}

                aria-label={`Move down line ${index + 1}`}
              >
                Move down
              </button>
              <button
                type="button"
                className="text-button"
                disabled={disabled || full}
                onClick={() => {
                  const next = [...lines];
                  // A copy is a new line: it must not claim the original's identity in Xero.
                  const copy: LineValue & { lineItemId?: string } = {
                    ...line,
                    key: nextKey(lines),
                  };
                  delete copy.lineItemId;
                  next.splice(index + 1, 0, copy);
                  onChange(next);
                }}

                aria-label={`Duplicate line ${index + 1}`}
              >
                Duplicate
              </button>
              {lines.length > minimum ? (
                <button
                  type="button"
                  className="text-button"
                  disabled={disabled}
                  onClick={() => onChange(lines.filter((other) => other.key !== line.key))}

                  aria-label={`Remove line ${index + 1}`}
                >
                  Remove
                </button>
              ) : null}
            </div>
          </fieldset>
        );
      })}
      <button
        type="button"
        disabled={disabled || full}
        onClick={() => onChange([...lines, newLine(lines)])}
      >
        Add line
      </button>
      {lines.length ? (
        <div className="quote-totals">
          <p>
            <strong>
              Subtotal{suffix}: {money(sums.subtotal)}
            </strong>
            {taxRate === undefined && basis === "EXCLUSIVE" ? (
              <span className="supporting"> Xero adds GST.</span>
            ) : null}
          </p>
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
