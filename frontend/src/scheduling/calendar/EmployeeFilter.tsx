import { Button } from "../../ui/Action";
import type { EmployeeMode } from "../calendarPreferences";
import type { CalendarPerson } from "./types";

/**
 * SCHED-CAL-04: My schedule / All / Selected employee modes. The chips are individual toggles that
 * name each employee.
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
        <Button
          aria-pressed={mode === "mine"}
          disabled={!meAvailable}
          onClick={() => onChange("mine", [])}
        >
          My schedule
        </Button>
        <Button aria-pressed={mode === "all"} onClick={() => onChange("all", [])}>
          All employees
        </Button>
        <Button
          aria-pressed={mode === "selected"}
          onClick={() => onChange("selected", [...shownIds])}
        >
          Selected ({mode === "all" ? people.length : shownIds.size})
        </Button>
      </div>
      <ul className="cal-legend" aria-label="Shown employees">
        {people.map((person) => (
          <li key={person.id}>
            <Button
              className="cal-legend-chip"
              aria-pressed={shownIds.has(person.id)}
              onClick={() => toggle(person.id)}
              title={`${shownIds.has(person.id) ? "Hide" : "Show"} ${person.name}`}
            >
              <span className="cal-swatch" aria-hidden="true" />
              {person.name}
              {!person.active ? " (Inactive)" : ""}
            </Button>
          </li>
        ))}
      </ul>
      <div className="cal-employee-bulk">
        <Button variant="text" onClick={() => onChange("all", [])}>
          Select all
        </Button>
        <Button variant="text" onClick={() => onChange("selected", [])}>
          Clear all
        </Button>
      </div>
    </div>
  );
}
