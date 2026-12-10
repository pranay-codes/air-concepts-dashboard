import { useId, useState } from "react";
import { dateLabel, localInput, timeLabel } from "./calendarModel";
import type { ScheduleEmployee, ScheduleEntry } from "./contracts";

const SEARCH_FROM = 7;

/** Worker choice with the recorded overlaps for the proposed times shown beside each person. */
export function ScheduleWorkers({
  employees,
  selected,
  single,
  disabled,
  overlaps,
  error,
  onChange,
}: {
  employees: ScheduleEmployee[];
  selected: string[];
  single: boolean;
  disabled: boolean;
  /** Null while there is nothing reliable to show. */
  overlaps: Map<string, ScheduleEntry[]> | null;
  error?: string;
  onChange(ids: string[]): void;
}) {
  const id = useId();
  const [filter, setFilter] = useState("");
  const offered = employees.filter((p) => p.active || selected.includes(p.id));
  const shown = offered.filter(
    (p) => selected.includes(p.id) || p.name.toLowerCase().includes(filter.trim().toLowerCase()),
  );
  const describe = (entries: ScheduleEntry[] | undefined) => {
    if (!entries?.length) return "No overlap recorded";
    const [first] = entries;
    return `Overlaps ${dateLabel(localInput(first!.startsAt).slice(0, 10))} ${timeLabel(first!.startsAt)}–${timeLabel(first!.endsAt)} · ${first!.customerName}${entries.length > 1 ? ` and ${entries.length - 1} more` : ""}`;
  };
  return (
    <fieldset
      className="schedule-workers"
      disabled={disabled}
      aria-describedby={error ? `${id}-error` : undefined}
    >
      <legend>{single ? "Worker" : "Assigned employees"}</legend>
      {offered.length >= SEARCH_FROM ? (
        <label>
          <span className="visually-hidden">Find a worker</span>
          <input
            type="search"
            placeholder="Find a worker"
            value={filter}
            onKeyDown={(e) => {
              if (e.key === "Enter") e.preventDefault();
            }}
            onChange={(e) => {
              e.stopPropagation();
              setFilter(e.target.value);
            }}
          />
        </label>
      ) : null}
      <div className="schedule-people">
        {shown.map((p) => {
          const name = `${p.name}${p.active ? "" : " (Inactive)"}`;
          const clash = !!overlaps?.get(p.id)?.length;
          return (
            <label key={p.id}>
              <input
                type={single ? "radio" : "checkbox"}
                name="schedule-employees"
                aria-label={name}
                aria-describedby={overlaps ? `${id}-${p.id}` : undefined}
                aria-invalid={error ? true : undefined}
                checked={selected.includes(p.id)}
                onChange={(e) =>
                  onChange(
                    single
                      ? [p.id]
                      : e.target.checked
                        ? [...selected, p.id]
                        : selected.filter((value) => value !== p.id),
                  )
                }
              />
              <span>
                {name}
                {overlaps ? (
                  <small id={`${id}-${p.id}`} className={clash ? "clash" : ""}>
                    {describe(overlaps.get(p.id))}
                  </small>
                ) : null}
              </span>
            </label>
          );
        })}
      </div>
      {!shown.length ? <p className="supporting">No employees match.</p> : null}
      {error ? (
        <p id={`${id}-error`} className="schedule-field-error">
          {error}
        </p>
      ) : null}
    </fieldset>
  );
}
