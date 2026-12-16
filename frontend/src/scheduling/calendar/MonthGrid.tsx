import { businessDate, dateLabel, overlaps, wallInstant, addDays } from "../calendarModel";
import type { ScheduleEntry } from "../contracts";
import { EventCard } from "./EventCard";
import type { CalendarActions, CardContext } from "./types";

const MAX_CHIPS = 3;

/** SCHED-CAL-02 Month: a high-level overview; "+N more" opens the day. */
export function MonthGrid({
  day,
  days,
  entries,
  ctx,
  actions,
  compact,
}: {
  day: string;
  days: string[];
  entries: ScheduleEntry[];
  ctx: CardContext;
  actions: CalendarActions;
  /** Mobile: coloured dots instead of titles; tapping a date opens its Day view. */
  compact: boolean;
}) {
  const today = businessDate();
  const sorted = [...entries].sort((a, b) => a.startsAt.localeCompare(b.startsAt));
  return (
    <div
      className="cal-scroll cal-month-scroll"
      role="region"
      aria-label="Month calendar"
      tabIndex={-1}
    >
      <div className="cal-month schedule-month">
        {days.slice(0, 7).map((date) => (
          <div key={date} className="cal-month-weekday" aria-hidden="true">
            {new Intl.DateTimeFormat("en-NZ", { weekday: "short", timeZone: "UTC" }).format(
              new Date(`${date}T12:00Z`),
            )}
          </div>
        ))}
        {days.map((date) => {
          const start = wallInstant(`${date}T00:00`);
          const end = wallInstant(`${addDays(date, 1)}T00:00`);
          const rows = sorted.filter((entry) => overlaps(entry.startsAt, entry.endsAt, start, end));
          const outside = date.slice(0, 7) !== day.slice(0, 7);
          return (
            <div
              key={date}
              className={`cal-month-cell${date === today ? " is-today" : ""}${outside ? " other-month" : ""}`}
              onDragOver={(event) => {
                event.preventDefault();
                event.currentTarget.classList.add("drag-over");
              }}
              onDragLeave={(event) => {
                if (!(
                  event.relatedTarget instanceof Node &&
                  event.currentTarget.contains(event.relatedTarget)
                ))
                  event.currentTarget.classList.remove("drag-over");
              }}
              onDrop={(event) => {
                event.stopPropagation();
                event.currentTarget.classList.remove("drag-over");
                actions.onDrop(event, date);
              }}
            >
              <button
                type="button"
                className="schedule-slot cal-month-slot"
                aria-label={`Add schedule on ${dateLabel(date)}`}
                onClick={() => (compact ? actions.onDay(date) : actions.onCreate(date))}
              />
              <button
                type="button"
                className="schedule-date cal-month-date"
                aria-label={`View day ${dateLabel(date)}${rows.length ? `, ${rows.length} commitments` : ""}`}
                aria-current={date === today ? "date" : undefined}
                onClick={() => actions.onDay(date)}
              >
                {Number(date.slice(-2))}
              </button>
              {compact ? (
                <span className="cal-month-dots" aria-hidden="true">
                  {rows.slice(0, 4).map((entry) => {
                    const id = entry.employeeIds.find((e) => ctx.shownIds.has(e));
                    const colour =
                      ctx.isVisible(entry) && id ? ctx.people.get(id)?.colour.solid : undefined;
                    return (
                      <span key={entry.id} style={{ background: colour ?? "var(--boundary)" }} />
                    );
                  })}
                  {rows.length > 4 ? <small>+{rows.length - 4}</small> : null}
                </span>
              ) : (
                <div className="cal-month-events">
                  {rows.slice(0, MAX_CHIPS).map((entry) => (
                    <EventCard
                      key={entry.id}
                      entry={entry}
                      ctx={ctx}
                      variant="month"
                      onOpen={actions.onOpen}
                    />
                  ))}
                  {rows.length > MAX_CHIPS ? (
                    <button
                      type="button"
                      className="schedule-more cal-month-more"
                      aria-label={`View all ${rows.length} commitments on ${dateLabel(date)}`}
                      onClick={() => actions.onDay(date)}
                    >
                      +{rows.length - MAX_CHIPS} more
                    </button>
                  ) : null}
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}
