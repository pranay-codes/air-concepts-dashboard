import { useMemo } from "react";
import { visibleDays, type CalendarView } from "./calendarModel";
import type { ScheduleEntry } from "./contracts";
import { AgendaList } from "./calendar/AgendaList";
import { MonthGrid } from "./calendar/MonthGrid";
import { TimeGrid, type GridColumn } from "./calendar/TimeGrid";
import type { CalendarActions, CalendarPerson, CardContext } from "./calendar/types";

/**
 * SCHED-CAL-02: chooses the view. Day, Work week and Week combine every shown employee in one timeline per
 * date; Team gives each shown employee a column and draws a shared entry in each assignee's column.
 */
export function ScheduleCalendar({
  day,
  view,
  people,
  entries,
  ctx,
  actions,
  workStartHour,
  workEndHour,
  mobile,
  allowDrag,
}: {
  day: string;
  view: CalendarView;
  /** The employees currently shown. */
  people: CalendarPerson[];
  /** Commitments involving at least one shown employee. */
  entries: ScheduleEntry[];
  ctx: CardContext;
  actions: CalendarActions;
  workStartHour: number;
  workEndHour: number;
  mobile: boolean;
  allowDrag: boolean;
}) {
  const days = useMemo(() => visibleDays(day, view), [day, view]);
  const columns = useMemo<GridColumn[]>(() => {
    if (view === "Team")
      return people.map((person) => ({
        key: person.id,
        date: day,
        employee: person,
        entries: entries.filter((entry) => entry.employeeIds.includes(person.id)),
      }));
    return days.map((date) => ({ key: date, date, entries }));
  }, [view, people, entries, days, day]);
  if (!people.length)
    return (
      <p className="cal-empty">
        No employees are selected. Choose employees, or select All employees, to see their
        schedules.
      </p>
    );
  if (view === "Month")
    return (
      <MonthGrid
        day={day}
        days={days}
        entries={entries}
        ctx={ctx}
        actions={actions}
        compact={mobile}
      />
    );
  if (view === "Agenda")
    return <AgendaList days={days} entries={entries} ctx={ctx} actions={actions} />;
  const team = view === "Team";
  return (
    <TimeGrid
      label={
        team
          ? "Team schedule by employee"
          : view === "Day"
            ? "Day schedule"
            : view === "WorkWeek"
              ? "Work week schedule"
              : "Week schedule"
      }
      columns={columns}
      scale={view === "Day" || team ? "instant" : "wall"}
      maxLanes={view === "Day" && !mobile ? 6 : 3}
      workStartHour={workStartHour}
      workEndHour={workEndHour}
      ctx={ctx}
      actions={actions}
      allowDrag={allowDrag}
      minColumn={team ? "9rem" : view === "Day" ? "12rem" : mobile ? "5.5rem" : "6.5rem"}
    />
  );
}
