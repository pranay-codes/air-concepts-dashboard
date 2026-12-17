import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import type { ScheduleEntry } from "../contracts";
import { assignees, entryNotes, entryTime, entryTitle, entryLabel } from "./EventCard";
import type { CardContext } from "./types";

export type PreviewState =
  | { kind: "entry"; entry: ScheduleEntry; anchor: HTMLElement }
  | { kind: "list"; entries: ScheduleEntry[]; anchor: HTMLElement };

/**
 * SCHED-CAL-09/10: a lightweight, non-modal commitment preview. Desktop shows a popover beside the card;
 * mobile shows a bottom sheet. Escape or an outside click closes it and focus returns to the card.
 */
export function EventPreview({
  preview,
  ctx,
  sheet,
  canEdit,
  onDetails,
  onAddPeriod,
  onPick,
  onClose,
  readOnly = false,
}: {
  preview: PreviewState;
  ctx: CardContext;
  sheet: boolean;
  canEdit(entry: ScheduleEntry): boolean;
  onDetails(entry: ScheduleEntry): void;
  onAddPeriod(entry: ScheduleEntry): void;
  onPick(entry: ScheduleEntry): void;
  onClose(restoreFocus: boolean): void;
  readOnly?: boolean;
}) {
  const box = useRef<HTMLDivElement>(null);
  const titleId = useId();
  const [position, setPosition] = useState<{ top: number; left: number } | null>(null);
  useLayoutEffect(() => {
    if (sheet || !box.current) return;
    const anchor = preview.anchor.getBoundingClientRect();
    const own = box.current.getBoundingClientRect();
    const gap = 8;
    const fitsRight = anchor.right + gap + own.width <= innerWidth - gap;
    const fitsLeft = anchor.left - gap - own.width >= gap;
    const clampLeft = (x: number) => Math.max(gap, Math.min(x, innerWidth - own.width - gap));
    const clampTop = (y: number) => Math.max(gap, Math.min(y, innerHeight - own.height - gap));
    let left: number;
    let top: number;
    if (fitsRight || fitsLeft) {
      // Beside the card, like Google Calendar and Outlook.
      left = fitsRight ? anchor.right + gap : anchor.left - gap - own.width;
      top = clampTop(anchor.top);
    } else {
      // A wide card (Day view): below it, above it, or overlapping its top edge.
      left = clampLeft(anchor.left + 24);
      top =
        anchor.bottom + gap + own.height <= innerHeight
          ? anchor.bottom + gap
          : anchor.top - gap - own.height >= gap
            ? anchor.top - gap - own.height
            : clampTop(anchor.top + 24);
    }
    setPosition({ top, left });
  }, [preview, sheet]);
  useEffect(() => {
    box.current?.focus();
    const outside = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!box.current?.contains(target) && !preview.anchor.contains(target)) onClose(false);
    };
    document.addEventListener("pointerdown", outside);
    return () => document.removeEventListener("pointerdown", outside);
  }, [preview, onClose]);
  const entry = preview.kind === "entry" ? preview.entry : null;
  return (
    <>
      {sheet ? <div className="cal-sheet-backdrop" aria-hidden="true" /> : null}
      <div
        ref={box}
        role="dialog"
        aria-labelledby={titleId}
        tabIndex={-1}
        className={`cal-preview${sheet ? " is-sheet" : ""}`}
        style={sheet ? undefined : (position ?? { top: -9999, left: -9999 })}
        onKeyDown={(event) => {
          if (event.key === "Escape") {
            event.stopPropagation();
            onClose(true);
          }
        }}
      >
        <div className="cal-preview-head">
          <h2 id={titleId}>
            {entry
              ? entryTitle(entry)
              : `${preview.kind === "list" ? preview.entries.length : 0} overlapping commitments`}
          </h2>
          <button
            type="button"
            className="cal-icon-button"
            aria-label="Close preview"
            onClick={() => onClose(true)}
          >
            ×
          </button>
        </div>
        {entry ? (
          <>
            <EntryDetails entry={entry} ctx={ctx} />
            {canEdit(entry) ? null : (
              <p className="cal-preview-hint">
                View only: you can't change this commitment's time or employees.
              </p>
            )}
          </>
        ) : preview.kind === "list" ? (
          <ul className="cal-preview-list">
            {preview.entries.map((item) => (
              <li key={item.id}>
                <button
                  type="button"
                  aria-label={entryLabel(item, ctx)}
                  onClick={() => onPick(item)}
                >
                  <strong>{entryTitle(item)}</strong>
                  <span>{entryTime(item)}</span>
                </button>
              </li>
            ))}
          </ul>
        ) : null}
        {entry && !readOnly ? (
          <div className="cal-preview-actions">
            <button type="button" className="primary" onClick={() => onDetails(entry)}>
              Open details
            </button>
            {/* The same rule as the schedule form's own button. */}
            {entry.jobId &&
            entry.externalJobId &&
            entry.status !== "CANCELLED" &&
            !["COMPLETED", "CANCELED"].includes(entry.jobStatus ?? "") ? (
              <button type="button" onClick={() => onAddPeriod(entry)}>
                Add another work period
              </button>
            ) : null}
          </div>
        ) : null}
      </div>
    </>
  );
}

function EntryDetails({ entry, ctx }: { entry: ScheduleEntry; ctx: CardContext }) {
  const notes = entryNotes(entry, ctx.conflicts.has(entry.id));
  return (
    <dl className="cal-preview-details">
      <dt>When</dt>
      <dd>{entryTime(entry)}</dd>
      <dt>Type</dt>
      <dd>{entry.kind === "QUOTING" ? "Quoting appointment" : "Operational job"}</dd>
      <dt>Assigned</dt>
      <dd className="cal-preview-people">
        {assignees(entry, ctx.people).map((p) => (
          <span key={p.id} className="cal-person-tag">
            <span
              className="cal-initials"
              style={{ background: p.colour.solid }}
              aria-hidden="true"
            >
              {p.initials}
            </span>
            {p.name}
            {entry.responsibleId === p.id && entry.kind === "QUOTING" ? " (responsible)" : ""}
          </span>
        ))}
      </dd>
      <dt>Customer</dt>
      <dd>{entry.customerName}</dd>
      <dt>Entity</dt>
      <dd>{entry.entityName}</dd>
      {entry.siteAddress ? (
        <>
          <dt>Site</dt>
          <dd>{entry.siteAddress}</dd>
        </>
      ) : null}
      {entry.description ? (
        <>
          <dt>Details</dt>
          <dd className="cal-preview-description">{entry.description}</dd>
        </>
      ) : null}
      {notes.length ? (
        <>
          <dt>Status</dt>
          <dd
            className={
              entry.syncStatus === "FAILED" || ctx.conflicts.has(entry.id)
                ? "schedule-event-warning"
                : ""
            }
          >
            {notes.join(" · ")}
          </dd>
        </>
      ) : null}
    </dl>
  );
}
