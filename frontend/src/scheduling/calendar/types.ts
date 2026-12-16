import type { DragEvent } from "react";
import type { ScheduleEmployee, ScheduleEntry } from "../contracts";
import type { EmployeeColour } from "../employeeColours";

export type CalendarPerson = ScheduleEmployee & { colour: EmployeeColour; initials: string };

/** Everything a commitment card needs; built once per render of the page so memoised cards stay cheap. */
export type CardContext = {
  people: ReadonlyMap<string, CalendarPerson>;
  /** Employees currently shown; the first shown assignee gives a card its colour. */
  shownIds: ReadonlySet<string>;
  /** False when the entity or activity filter hides details: the card renders as a neutral Busy block. */
  isVisible(entry: ScheduleEntry): boolean;
  conflicts: ReadonlySet<string>;
  canDrag(entry: ScheduleEntry): boolean;
  selectedId: string | null;
};

export type CalendarActions = {
  /** start/end are exact instants when known (time grid), otherwise the form's default time is used. */
  onCreate(date: string, employeeId?: string, start?: string, end?: string): void;
  /**
   * pointer is the instant under the pointer in a time grid, null for a time that does not exist because
   * of daylight saving, and undefined for a date-only target such as a Month cell.
   */
  onDrop(event: DragEvent, date: string, employeeId?: string, pointer?: string | null): void;
  onOpen(entry: ScheduleEntry, anchor: HTMLElement): void;
  onOverflow(entries: ScheduleEntry[], anchor: HTMLElement): void;
  onDay(date: string): void;
};

export const ENTRY_DRAG = "application/x-schedule-entry";
export const RESIZE_DRAG = "application/x-schedule-resize";
/** Milliseconds between an entry's start and the point where it was grabbed. */
export const OFFSET_DRAG = "application/x-schedule-offset";
