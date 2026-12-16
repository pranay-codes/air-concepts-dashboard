import {
  addDays,
  businessDate,
  longDateLabel,
  overlaps,
  timeLabel,
  wallInstant,
} from "../calendarModel";
import type { ScheduleEntry } from "../contracts";
import { NEUTRAL_COLOUR } from "../employeeColours";
import { assignees, entryLabel, entryNotes, entryTitle } from "./EventCard";
import type { CalendarActions, CardContext } from "./types";

/**
 * SCHED-CAL-11: commitments in date order, grouped by Auckland date. A commitment spanning several days is
 * listed under each day it covers. Filtered-out commitments are omitted rather than shown as Busy rows.
 */
export function AgendaList({
  days,
  entries,
  ctx,
  actions,
}: {
  days: string[];
  entries: ScheduleEntry[];
  ctx: CardContext;
  actions: CalendarActions;
}) {
  const today = businessDate();
  const tomorrow = addDays(today, 1);
  const visible = entries
    .filter((entry) => ctx.isVisible(entry))
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt) || a.endsAt.localeCompare(b.endsAt));
  const groups = days
    .map((date) => {
      const start = wallInstant(`${date}T00:00`);
      const end = wallInstant(`${addDays(date, 1)}T00:00`);
      return {
        date,
        start,
        end,
        rows: visible.filter((e) => overlaps(e.startsAt, e.endsAt, start, end)),
      };
    })
    .filter((group) => group.rows.length);
  return (
    <div className="cal-scroll cal-agenda" role="region" aria-label="Agenda" tabIndex={-1}>
      {groups.length ? null : (
        <p className="cal-empty">
          No commitments from {longDateLabel(days[0]!)} for the next {days.length} days.
        </p>
      )}
      {groups.map((group) => (
        <section
          key={group.date}
          className={`cal-agenda-day${group.date === today ? " is-today" : ""}`}
          aria-labelledby={`agenda-${group.date}`}
        >
          <h3 id={`agenda-${group.date}`}>
            <button
              type="button"
              onClick={() => actions.onDay(group.date)}
              aria-label={`View day ${longDateLabel(group.date)}`}
            >
              {group.date === today ? "Today · " : group.date === tomorrow ? "Tomorrow · " : ""}
              {longDateLabel(group.date)}
            </button>
          </h3>
          <ul>
            {group.rows.map((entry) => {
              const people = assignees(entry, ctx.people);
              const before = Date.parse(entry.startsAt) < Date.parse(group.start);
              const after = Date.parse(entry.endsAt) > Date.parse(group.end);
              const notes = entryNotes(entry, ctx.conflicts.has(entry.id));
              const lead = people.find((p) => ctx.shownIds.has(p.id))?.colour ?? NEUTRAL_COLOUR;
              return (
                <li key={entry.id}>
                  <button
                    type="button"
                    className={`cal-agenda-item ${entry.kind === "QUOTING" ? "quoting" : "operational"}`}
                    style={{ "--ev-solid": lead.solid } as React.CSSProperties}
                    aria-label={entryLabel(entry, ctx)}
                    onClick={(event) => actions.onOpen(entry, event.currentTarget)}
                  >
                    <span className="cal-agenda-time">
                      {before && after
                        ? "All day"
                        : before
                          ? `Until ${timeLabel(entry.endsAt)}`
                          : after
                            ? `From ${timeLabel(entry.startsAt)}, continues`
                            : `${timeLabel(entry.startsAt)} – ${timeLabel(entry.endsAt)}`}
                    </span>
                    <span className="cal-agenda-main">
                      <strong>{entryTitle(entry)}</strong>
                      <span className="cal-agenda-people">
                        {people.map((p) => (
                          <span key={p.id} className="cal-person-tag">
                            <span
                              className="cal-initials"
                              style={{ background: p.colour.solid }}
                              aria-hidden="true"
                            >
                              {p.initials}
                            </span>
                            {p.name}
                          </span>
                        ))}
                      </span>
                      <span className="cal-agenda-meta">
                        {entry.kind === "QUOTING" ? "Quoting appointment" : "Operational job"} ·{" "}
                        {entry.entityName}
                        {notes.length ? ` · ${notes.join(" · ")}` : ""}
                      </span>
                    </span>
                  </button>
                </li>
              );
            })}
          </ul>
        </section>
      ))}
    </div>
  );
}
