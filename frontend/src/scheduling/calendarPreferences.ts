import { isCalendarView, type CalendarView } from "./calendarModel";

/** SCHED-CAL-04/06: per-user calendar preferences, held in this browser only. They contain no customer data. */
export type EmployeeMode = "mine" | "all" | "selected";
export type CalendarPreferences = {
  /** Undefined until the user chooses one, so the device default applies. */
  view?: CalendarView;
  employeeMode: EmployeeMode;
  selectedEmployeeIds: string[];
  entityId: string;
  workStartHour: number;
  workEndHour: number;
};
export const DEFAULT_PREFERENCES: CalendarPreferences = {
  employeeMode: "all",
  selectedEmployeeIds: [],
  entityId: "",
  workStartHour: 7,
  workEndHour: 19,
};
const key = (subject: string) => `air-concepts.scheduling-calendar.v1:${subject}`;
const hour = (value: unknown) =>
  typeof value === "number" && Number.isInteger(value) && value >= 0 && value <= 24;

export function readPreferences(subject: string, storage: Storage | undefined = safeStorage()) {
  let raw: unknown;
  try {
    raw = JSON.parse(storage?.getItem(key(subject)) ?? "null");
  } catch {
    raw = null;
  }
  if (!raw || typeof raw !== "object") return { ...DEFAULT_PREFERENCES };
  const value = raw as Record<string, unknown>;
  const hoursValid =
    hour(value.workStartHour) &&
    hour(value.workEndHour) &&
    (value.workStartHour as number) < (value.workEndHour as number);
  return {
    view: isCalendarView(value.view) ? value.view : undefined,
    employeeMode: ["mine", "all", "selected"].includes(value.employeeMode as string)
      ? (value.employeeMode as EmployeeMode)
      : DEFAULT_PREFERENCES.employeeMode,
    selectedEmployeeIds:
      Array.isArray(value.selectedEmployeeIds) &&
      value.selectedEmployeeIds.every((id) => typeof id === "string")
        ? (value.selectedEmployeeIds as string[]).slice(0, 500)
        : [],
    entityId: typeof value.entityId === "string" ? value.entityId : "",
    workStartHour: hoursValid ? (value.workStartHour as number) : DEFAULT_PREFERENCES.workStartHour,
    workEndHour: hoursValid ? (value.workEndHour as number) : DEFAULT_PREFERENCES.workEndHour,
  } satisfies CalendarPreferences;
}

export function writePreferences(
  subject: string,
  preferences: CalendarPreferences,
  storage: Storage | undefined = safeStorage(),
) {
  try {
    storage?.setItem(key(subject), JSON.stringify(preferences));
  } catch {
    /* Private browsing or a full quota: preferences then last for this visit only. */
  }
}

function safeStorage(): Storage | undefined {
  try {
    return typeof window === "undefined" ? undefined : window.localStorage;
  } catch {
    return undefined;
  }
}
