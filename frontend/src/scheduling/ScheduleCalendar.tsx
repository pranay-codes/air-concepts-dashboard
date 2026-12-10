import { useEffect, useRef, useState, type DragEvent, type ReactNode } from "react";
import {
  addDays,
  businessDate,
  dateLabel,
  overlaps,
  timeLabel,
  wallInstant,
  type CalendarView,
} from "./calendarModel";
import type { ScheduleEmployee, ScheduleEntry } from "./contracts";

const shortDate = (date: string) =>
  new Intl.DateTimeFormat("en-NZ", {
    weekday: "short",
    day: "numeric",
    timeZone: "UTC",
  }).format(new Date(`${date}T12:00Z`));
const dayClass = (date: string) =>
  `${date === businessDate() ? " is-today" : ""}${[0, 6].includes(new Date(`${date}T12:00Z`).getUTCDay()) ? " is-weekend" : ""}`;

export function ScheduleCalendar({
  day,
  view,
  from,
  employees,
  entries,
  renderEntry,
  onCreate,
  onDrop,
  onDay,
}: {
  day: string;
  view: CalendarView;
  from: string;
  employees: ScheduleEmployee[];
  entries: ScheduleEntry[];
  renderEntry(entry: ScheduleEntry, employee?: string): ReactNode;
  onCreate(date: string, employee?: string, start?: string): void;
  onDrop(event: DragEvent, date: string, employee?: string, start?: string): void;
  onDay(date: string): void;
}) {
  const timeline = useRef<HTMLDivElement>(null);
  const [hourFocus, setHourFocus] = useState<Record<string, number>>({});
  useEffect(() => {
    if (view === "Day" && timeline.current) timeline.current.scrollTop = 7 * 96;
  }, [view, day]);
  const start = Date.parse(wallInstant(`${day}T00:00`));
  const end = Date.parse(wallInstant(`${addDays(day, 1)}T00:00`));
  const hours = Array.from({ length: (end - start) / 3600000 }, (_, i) =>
    new Date(start + i * 3600000).toISOString(),
  );
  const days = Array.from({ length: view === "Month" ? 42 : 7 }, (_, i) => addDays(from, i));
  const boundaries = new Map(
    days.map((date) => [
      date,
      [wallInstant(`${date}T00:00`), wallInstant(`${addDays(date, 1)}T00:00`)],
    ]),
  );
  const onDate = (entry: ScheduleEntry, date: string) =>
    overlaps(entry.startsAt, entry.endsAt, boundaries.get(date)![0]!, boundaries.get(date)![1]!);
  function dropTarget(
    date: string,
    employee?: string,
    timeAtPointer?: (event: DragEvent<HTMLElement>) => string,
  ) {
    return {
      onDragOver: (event: DragEvent<HTMLElement>) => {
        event.preventDefault();
        event.currentTarget.classList.add("drag-over");
      },
      onDragLeave: (event: DragEvent<HTMLElement>) => {
        if (!(
          event.relatedTarget instanceof Node && event.currentTarget.contains(event.relatedTarget)
        ))
          event.currentTarget.classList.remove("drag-over");
      },
      onDrop: (event: DragEvent<HTMLElement>) => {
        event.stopPropagation();
        event.currentTarget.classList.remove("drag-over");
        onDrop(event, date, employee, timeAtPointer?.(event));
      },
    };
  }
  function slot(date: string, employee?: ScheduleEmployee, start?: string, hourIndex?: number) {
    return (
      <button
        type="button"
        className="schedule-slot"
        aria-label={`Add schedule ${employee?.name ?? "on"} ${dateLabel(date)}${start ? ` ${timeLabel(start)}${hours.length !== 24 ? ` ${offsetLabel(start)}` : ""}` : ""}`}
        tabIndex={
          hourIndex === undefined ||
          hourIndex === Math.min(hourFocus[employee?.id ?? ""] ?? 8, hours.length - 1)
            ? 0
            : -1
        }
        onKeyDown={(event) => {
          if (
            hourIndex === undefined ||
            !employee ||
            !["ArrowUp", "ArrowDown", "Home", "End"].includes(event.key)
          )
            return;
          event.preventDefault();
          const slots = event.currentTarget
            .closest(".schedule-day-column")!
            .querySelectorAll<HTMLButtonElement>(".schedule-slot");
          const next =
            event.key === "Home"
              ? 0
              : event.key === "End"
                ? slots.length - 1
                : Math.max(
                    0,
                    Math.min(slots.length - 1, hourIndex + (event.key === "ArrowUp" ? -1 : 1)),
                  );
          setHourFocus((current) => ({ ...current, [employee.id]: next }));
          slots[next]?.focus();
        }}
        onClick={() => onCreate(date, employee?.id, start)}
      />
    );
  }
  if (!employees.length) return <p>No employees are available for this view.</p>;
  if (view === "Week")
    return (
      <div
        className="schedule-scroll"
        role="region"
        aria-label="Weekly employee calendar"
        tabIndex={0}
      >
        <table className="schedule-week">
          <caption className="visually-hidden">Weekly employee commitments</caption>
          <thead>
            <tr>
              <th scope="col">Employee</th>
              {days.map((date) => (
                <th
                  key={date}
                  scope="col"
                  className={dayClass(date)}
                  aria-current={date === businessDate() ? "date" : undefined}
                >
                  <button
                    type="button"
                    onClick={() => onDay(date)}
                    aria-label={`View day ${dateLabel(date)}`}
                  >
                    {shortDate(date)}
                  </button>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {employees.map((person) => (
              <tr key={person.id}>
                <th scope="row">
                  <span className="schedule-avatar" aria-hidden="true">
                    {person.name.slice(0, 1)}
                  </span>
                  {person.name}
                  {!person.active ? " (Inactive)" : ""}
                </th>
                {days.map((date) => (
                  <td key={date} className={dayClass(date)}>
                    <div className="schedule-cell" {...dropTarget(date, person.id)}>
                      {slot(date, person)}
                      {entries
                        .filter((e) => e.employeeIds.includes(person.id) && onDate(e, date))
                        .map((e) => renderEntry(e, person.id))}
                    </div>
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    );
  if (view === "Month")
    return (
      <div className="schedule-scroll" role="region" aria-label="Month calendar" tabIndex={0}>
        <div className="schedule-month">
          {days.slice(0, 7).map((date) => (
            <div key={date} className="schedule-month-weekday">
              {shortDate(date).split(" ")[0]}
            </div>
          ))}
          {days.map((date) => {
            const rows = entries.filter((e) => onDate(e, date));
            return (
              <div
                key={date}
                className={`${dayClass(date)}${date.slice(0, 7) !== day.slice(0, 7) ? " other-month" : ""}`}
              >
                <button
                  type="button"
                  className="schedule-date"
                  aria-label={`View day ${dateLabel(date)}`}
                  onClick={() => onDay(date)}
                  aria-current={date === businessDate() ? "date" : undefined}
                >
                  {Number(date.slice(-2))}
                </button>
                <div className="schedule-cell" {...dropTarget(date)}>
                  {slot(date)}
                  {rows.slice(0, 3).map((e) => renderEntry(e))}
                </div>
                {rows.length > 3 ? (
                  <button type="button" className="schedule-more" onClick={() => onDay(date)}>
                    View all {rows.length} commitments
                  </button>
                ) : null}
              </div>
            );
          })}
        </div>
      </div>
    );
  return (
    <div
      ref={timeline}
      className="schedule-scroll schedule-day-scroll"
      role="region"
      aria-label="Hourly employee timeline"
      tabIndex={0}
    >
      <div
        className="schedule-day"
        style={{ gridTemplateColumns: `84px repeat(${employees.length}, minmax(180px, 1fr))` }}
      >
        <div className="schedule-day-heading">Auckland</div>
        {employees.map((p) => (
          <div key={p.id} className="schedule-day-heading">
            {p.name}
            {!p.active ? " (Inactive)" : ""}
          </div>
        ))}
        <div className="schedule-hours">
          {hours.map((hour) => (
            <div key={hour}>
              {timeLabel(hour)}
              {hours.length !== 24 ? <small>{offsetLabel(hour)}</small> : null}
            </div>
          ))}
        </div>
        {employees.map((person) => {
          const rows = entries.filter((e) => e.employeeIds.includes(person.id) && onDate(e, day));
          const positioned = positionEntries(rows, start, end);
          return (
            <div
              key={person.id}
              className={`schedule-day-column${dayClass(day)}`}
              {...dropTarget(
                day,
                person.id,
                (event) =>
                  hours[
                    Math.min(
                      hours.length - 1,
                      Math.max(
                        0,
                        Math.floor(
                          (event.clientY - event.currentTarget.getBoundingClientRect().top) / 96,
                        ),
                      ),
                    )
                  ]!,
              )}
            >
              {hours.map((hour, index) => (
                <div className="schedule-hour-slot" key={hour}>
                  {slot(day, person, hour, index)}
                </div>
              ))}
              {positioned.map(({ entry, top, height, lane, lanes }) => (
                <div
                  key={entry.id}
                  className="schedule-day-event"
                  style={{
                    top,
                    height,
                    left: `calc(${(lane * 100) / lanes}% + 2px)`,
                    width: `calc(${100 / lanes}% - 4px)`,
                  }}
                >
                  {renderEntry(entry, person.id)}
                </div>
              ))}
            </div>
          );
        })}
      </div>
    </div>
  );
}

/** Pack overlapping visual intervals into lanes so short or concurrent visits stay reachable. */
function positionEntries(entries: ScheduleEntry[], start: number, end: number) {
  const rows = entries
    .map((entry) => {
      const top = ((Math.max(start, Date.parse(entry.startsAt)) - start) / 3600000) * 96;
      return {
        entry,
        top,
        height: Math.min(
          ((end - start) / 3600000) * 96 - top,
          Math.max(
            64,
            ((Math.min(end, Date.parse(entry.endsAt)) -
              Math.max(start, Date.parse(entry.startsAt))) /
              3600000) *
              96,
          ),
        ),
        lane: 0,
        lanes: 1,
      };
    })
    .sort((a, b) => a.top - b.top);
  let group: typeof rows = [],
    laneEnds: number[] = [];
  for (const row of rows) {
    if (group.length && laneEnds.every((value) => value <= row.top)) {
      group.forEach((item) => {
        item.lanes = laneEnds.length;
      });
      group = [];
      laneEnds = [];
    }
    const free = laneEnds.findIndex((value) => value <= row.top);
    row.lane = free < 0 ? laneEnds.length : free;
    laneEnds[row.lane] = row.top + row.height;
    group.push(row);
  }
  group.forEach((item) => {
    item.lanes = laneEnds.length;
  });
  return rows;
}

function offsetLabel(instant: string) {
  return (
    new Intl.DateTimeFormat("en-NZ", { timeZone: "Pacific/Auckland", timeZoneName: "shortOffset" })
      .formatToParts(new Date(instant))
      .find((part) => part.type === "timeZoneName")?.value ?? ""
  );
}
