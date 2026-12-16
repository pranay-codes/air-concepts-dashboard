import type { EmployeeMode } from "../calendarPreferences";
import type { CalendarPerson } from "./types";

/**
 * SCHED-CAL-04: My schedule / All / Selected employee modes. The chips double as the colour legend and
 * individual toggles; names are always shown so colour is never the only cue.
 */
export function EmployeeFilter({
  people,
  mode,
  shownIds,
  meAvailable,
  onChange,
}: {
  people: CalendarPerson[];
  mode: EmployeeMode;
  shownIds: ReadonlySet<string>;
  meAvailable: boolean;
  onChange(mode: EmployeeMode, selected: string[]): void;
}) {
  const toggle = (id: string) => {
    const next = new Set(shownIds);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    onChange(
      next.size === people.length ? "all" : "selected",
      people.filter((p) => next.has(p.id)).map((p) => p.id),
    );
  };
  return (
    <div className="cal-employees" role="group" aria-label="Employees">
      <div className="cal-segmented cal-employee-modes" role="group" aria-label="Employee view">
        <button
          type="button"
          aria-pressed={mode === "mine"}
          disabled={!meAvailable}
          onClick={() => onChange("mine", [])}
        >
          My schedule
        </button>
        <button type="button" aria-pressed={mode === "all"} onClick={() => onChange("all", [])}>
          All employees
        </button>
        <button
          type="button"
          aria-pressed={mode === "selected"}
          onClick={() => onChange("selected", [...shownIds])}
        >
          Selected ({mode === "all" ? people.length : shownIds.size})
        </button>
      </div>
      <ul className="cal-legend" aria-label="Employee colours">
        {people.map((person) => (
          <li key={person.id}>
            <button
              type="button"
              className="cal-legend-chip"
              aria-pressed={shownIds.has(person.id)}
              style={
                {
                  "--ev-solid": person.colour.solid,
                  "--ev-surface": person.colour.surface,
                  "--ev-ink": person.colour.ink,
                } as React.CSSProperties
              }
              onClick={() => toggle(person.id)}
              title={`${shownIds.has(person.id) ? "Hide" : "Show"} ${person.name} (${person.colour.name})`}
            >
              <span className="cal-swatch" aria-hidden="true" />
              {person.name}
              {!person.active ? " (Inactive)" : ""}
            </button>
          </li>
        ))}
      </ul>
      <div className="cal-employee-bulk">
        <button type="button" className="cal-link" onClick={() => onChange("all", [])}>
          Select all
        </button>
        <button type="button" className="cal-link" onClick={() => onChange("selected", [])}>
          Clear all
        </button>
      </div>
    </div>
  );
}
