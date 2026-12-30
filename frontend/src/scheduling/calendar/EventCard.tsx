import { Button } from "../../ui/Action";
import { memo, type CSSProperties, type DragEvent } from "react";
import { dateLabel, localInput, timeLabel } from "../calendarModel";
import { HOUR_PX } from "../calendarLayout";
import { jobLabel, type ScheduleEntry } from "../contracts";
import { activityLabel } from "../jobTypes";
import { NEUTRAL_COLOUR } from "../employeeColours";
import {
  ENTRY_DRAG,
  OFFSET_DRAG,
  RESIZE_DRAG,
  type CalendarPerson,
  type CardContext,
} from "./types";

export const statusText = (status: string) =>
  status[0] + status.slice(1).toLowerCase().replaceAll("_", " ");

/** The short word a title starts with; older job work has no recorded type. */
const typeWord = (entry: ScheduleEntry) =>
  entry.kind === "QUOTING" ? "Quoting" : entry.jobType ? activityLabel(entry) : "Job";

export function entryTitle(entry: ScheduleEntry) {
  return [typeWord(entry), entry.externalJobId ? jobLabel(entry) : "", entry.customerName]
    .filter(Boolean)
    .join(" · ");
}

/** "8am", "7:30pm": compact Auckland start times for Month chips. */
export function shortTime(instant: string) {
  const [hour, minute] = localInput(instant).slice(11).split(":").map(Number) as [number, number];
  return `${hour % 12 || 12}${minute ? `:${String(minute).padStart(2, "0")}` : ""}${hour < 12 ? "am" : "pm"}`;
}

export function entryTime(entry: ScheduleEntry) {
  const startDay = localInput(entry.startsAt).slice(0, 10);
  const endDay = localInput(entry.endsAt).slice(0, 10);
  return startDay !== endDay
    ? `${dateLabel(startDay)} ${timeLabel(entry.startsAt)} – ${dateLabel(endDay)} ${timeLabel(entry.endsAt)}`
    : `${timeLabel(entry.startsAt)}–${timeLabel(entry.endsAt)}`;
}

export function assignees(entry: ScheduleEntry, people: ReadonlyMap<string, CalendarPerson>) {
  return entry.employeeIds.map(
    (id) =>
      people.get(id) ?? {
        id,
        name: "Inactive employee",
        active: false,
        colour: NEUTRAL_COLOUR,
        initials: "?",
      },
  );
}

/** Status, conflict and sync notes; empty for an ordinary scheduled commitment. */
export function entryNotes(entry: ScheduleEntry, conflict: boolean) {
  return [
    entry.status !== "SCHEDULED" ? statusText(entry.status) : "",
    conflict ? "Conflict" : "",
    entry.syncStatus ? `vWork ${entry.syncStatus.toLowerCase()}` : "",
  ].filter(Boolean);
}

/** SCHED-CAL-14: a full spoken description, so nothing depends on colour, truncation or hover. */
export function entryLabel(entry: ScheduleEntry, ctx: CardContext) {
  return [
    entryTitle(entry),
    entryTime(entry),
    assignees(entry, ctx.people)
      .map((p) => p.name)
      .join(", "),
    entry.entityName,
    ...entryNotes(entry, ctx.conflicts.has(entry.id)),
  ].join(", ");
}

/** A card's colour: the first shown assignee's (the column's in Team view), else neutral. */
function colourFor(entry: ScheduleEntry, ctx: CardContext, column?: string) {
  const id = column ?? entry.employeeIds.find((employee) => ctx.shownIds.has(employee));
  return (id && ctx.people.get(id)?.colour) || NEUTRAL_COLOUR;
}

export type CardVariant = "timed" | "allday" | "month";

/** SCHED-CAL-07: a compact Google/Outlook-style commitment card. */
export const EventCard = memo(function EventCard({
  entry,
  ctx,
  variant,
  column,
  height,
  segmentOffsetMs = 0,
  onOpen,
  resizable = false,
}: {
  entry: ScheduleEntry;
  ctx: CardContext;
  variant: CardVariant;
  /** Team view: the employee column the card is drawn in. */
  column?: string;
  height?: number;
  /** How far into the commitment this segment starts, so a dragged segment keeps its time offset. */
  segmentOffsetMs?: number;
  onOpen(entry: ScheduleEntry, anchor: HTMLElement): void;
  resizable?: boolean;
}) {
  if (!ctx.isVisible(entry))
    return (
      <span className="schedule-busy cal-busy">
        Busy · {timeLabel(entry.startsAt)}–{timeLabel(entry.endsAt)}
      </span>
    );
  const colour = colourFor(entry, ctx, column);
  const people = assignees(entry, ctx.people);
  const conflict = ctx.conflicts.has(entry.id);
  // "Quoted" stays in the label, tooltip and preview; on the card it only crowds out the details.
  const notes = entryNotes(entry, conflict).filter((note) => note !== statusText("QUOTED"));
  const draggable = ctx.canDrag(entry);
  const label = entryLabel(entry, ctx);
  const size =
    height === undefined
      ? ""
      : height < 34
        ? " is-tiny"
        : height < 58
          ? " is-short"
          : height < 88
            ? " is-medium"
            : "";
  const style = {
    "--ev-surface": colour.surface,
    "--ev-ink": colour.ink,
    "--ev-solid": colour.solid,
    "--ev-stripe":
      people.length > 1 && column === undefined
        ? `linear-gradient(${people
            .map(
              (p, i) =>
                `${p.colour.solid} ${(i * 100) / people.length}% ${((i + 1) * 100) / people.length}%`,
            )
            .join(", ")})`
        : colour.solid,
  } as CSSProperties;
  function dragStart(event: DragEvent<HTMLButtonElement>) {
    event.dataTransfer.setData(ENTRY_DRAG, entry.id);
    const within =
      variant === "timed"
        ? ((event.clientY - event.currentTarget.getBoundingClientRect().top) / HOUR_PX) * 3600000
        : 0;
    event.dataTransfer.setData(
      OFFSET_DRAG,
      String(Math.max(0, Math.round(segmentOffsetMs + within))),
    );
    event.dataTransfer.effectAllowed = "move";
  }
  return (
    <div
      className={`schedule-activity cal-event-wrap variant-${variant}${size}${notes.length ? " has-notes" : ""}${ctx.selectedId === entry.id ? " is-selected" : ""}`}
    >
      <Button
        className={`schedule-event cal-event ${entry.kind === "QUOTING" ? "quoting" : "operational"}${conflict ? " has-conflict" : ""}${entry.status === "CANCELLED" ? " is-cancelled" : ""}`}
        style={style}
        draggable={draggable}
        onDragStart={draggable ? dragStart : undefined}
        onClick={(event) => onOpen(entry, event.currentTarget)}
        aria-label={label}
        title={label.replaceAll(", ", "\n")}
      >
        <span className="cal-event-title">
          <span
            className={`cal-kind ${entry.kind === "QUOTING" ? "quoting" : "operational"}`}
            aria-hidden="true"
          >
            {entry.kind === "QUOTING" ? "Q" : "J"}
          </span>
          {variant === "month" ? (
            <span className="cal-event-start">{shortTime(entry.startsAt)}</span>
          ) : null}
          <span className="cal-event-text">
            {/* The Q/J icon shows the type, so the word is kept for assistive text and search only. */}
            <span className="cal-kind-word">{typeWord(entry)} · </span>
            {entry.externalJobId ? `${jobLabel(entry)} · ` : ""}
            {entry.customerName}
          </span>
        </span>
        {variant === "month" ? null : (
          <>
            <span className="cal-event-time">
              <span className="cal-time-full">{entryTime(entry)}</span>
              <span className="cal-time-start" aria-hidden="true">
                {shortTime(entry.startsAt)}
              </span>
            </span>
            <span className="cal-event-people" aria-hidden="true">
              {people.map((p) => (
                <span key={p.id} className="cal-initials" style={{ background: p.colour.solid }}>
                  {p.initials}
                </span>
              ))}
              <span className="cal-event-names">{people.map((p) => p.name).join(", ")}</span>
            </span>
            <span className="cal-event-meta">
              {entry.jobType ? `${activityLabel(entry)} · ` : ""}
              {entry.entityName}
            </span>
          </>
        )}
        {notes.length ? (
          <span
            className={`cal-event-notes${entry.syncStatus === "FAILED" || conflict ? " schedule-event-warning" : ""}`}
          >
            {notes.join(" · ")}
          </span>
        ) : null}
      </Button>
      {resizable && draggable ? (
        <Button
          type="button"
          tabIndex={-1}
          className="schedule-resize cal-resize"
          draggable
          aria-label={`Change duration ${entry.customerName}`}
          onDragStart={(event) => {
            event.stopPropagation();
            event.dataTransfer.setData(RESIZE_DRAG, entry.id);
            event.dataTransfer.effectAllowed = "move";
          }}
          onClick={(event) => onOpen(entry, event.currentTarget)}
        />
      ) : null}
    </div>
  );
});
