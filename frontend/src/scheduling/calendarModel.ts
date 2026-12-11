export type CalendarView = "Day" | "Week" | "Month";
const parts = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Pacific/Auckland",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});
export function localInput(instant: string): string {
  const values = Object.fromEntries(
    parts.formatToParts(new Date(instant)).map((p) => [p.type, p.value]),
  );
  return `${values.year}-${values.month}-${values.day}T${values.hour}:${values.minute}`;
}
export const businessDate = () => localInput(new Date().toISOString()).slice(0, 10);
export function addDays(day: string, count: number): string {
  return new Date(Date.parse(`${day}T12:00:00Z`) + count * 86400000).toISOString().slice(0, 10);
}
export function navigateDate(day: string, view: CalendarView, direction: number): string {
  if (view !== "Month") return addDays(day, direction * (view === "Week" ? 7 : 1));
  const date = new Date(`${day.slice(0, 7)}-01T12:00:00Z`);
  date.setUTCMonth(date.getUTCMonth() + direction);
  return date.toISOString().slice(0, 10);
}
export function calendarRange(day: string, view: CalendarView): { from: string; to: string } {
  if (view === "Day") return { from: day, to: addDays(day, 1) };
  const base = view === "Month" ? `${day.slice(0, 7)}-01` : day;
  const weekday = new Date(`${base}T12:00Z`).getUTCDay();
  const from = addDays(base, -(weekday === 0 ? 6 : weekday - 1));
  return { from, to: addDays(from, view === "Month" ? 42 : 7) };
}
/** Both candidates are exposed during autumn overlap; gaps are rejected instead of silently moved. */
export function wallTimeCandidates(value: string): string[] {
  const naive = Date.parse(`${value}:00Z`);
  if (!Number.isFinite(naive)) return [];
  return [13, 12]
    .map((offset) => new Date(naive - offset * 3600000).toISOString())
    .filter((instant) => localInput(instant) === value);
}
export function wallInstant(value: string, offsetChoice = 0): string {
  const candidates = wallTimeCandidates(value);
  const result = candidates[candidates.length === 1 ? 0 : offsetChoice];
  if (!result)
    throw new Error(
      "This Auckland time does not exist because of daylight saving. Choose another time.",
    );
  return result;
}
/** Match the occurrence by minute while retaining the original seconds/milliseconds separately. */
export function offsetForInstant(instant: string): number {
  const minute = new Date(Math.floor(Date.parse(instant) / 60000) * 60000).toISOString();
  return Math.max(0, wallTimeCandidates(localInput(instant)).indexOf(minute));
}
export function overlaps(a: string, b: string, c: string, d: string): boolean {
  return Date.parse(a) < Date.parse(d) && Date.parse(c) < Date.parse(b);
}
/** One sweep per employee; avoids rescanning every event for every rendered calendar cell. */
export function conflictingEntryIds(
  entries: {
    id: string;
    status: string;
    startsAt: string;
    endsAt: string;
    employeeIds: string[];
  }[],
): Set<string> {
  const byEmployee = new Map<string, { id: string; start: number; end: number }[]>();
  for (const entry of entries)
    if (entry.status !== "CANCELLED")
      for (const employee of entry.employeeIds) {
        const rows = byEmployee.get(employee) ?? [];
        rows.push({
          id: entry.id,
          start: Date.parse(entry.startsAt),
          end: Date.parse(entry.endsAt),
        });
        byEmployee.set(employee, rows);
      }
  const result = new Set<string>();
  for (const rows of byEmployee.values()) {
    rows.sort((a, b) => a.start - b.start || a.end - b.end);
    let latest: { id: string; start: number; end: number } | undefined;
    for (const row of rows) {
      if (latest && row.start < latest.end) {
        result.add(row.id);
        result.add(latest.id);
      }
      if (!latest || row.end > latest.end) latest = row;
    }
  }
  return result;
}
/** SR-FR-26: the designated Service Manager of the entry's entity manages entries that have not started. */
export function managesUpcoming(
  entry: { startsAt: string; entityId?: string },
  serviceManagerEntityIds: readonly string[] = [],
): boolean {
  return (
    !!entry.entityId &&
    serviceManagerEntityIds.includes(entry.entityId) &&
    Date.parse(entry.startsAt) >= Date.now()
  );
}
export function canEdit(
  profile: { subject: string; role: string },
  entry: { startsAt: string; employeeIds: string[]; status: string; entityId?: string },
  serviceManagerEntityIds?: readonly string[],
): boolean {
  return (
    !["QUOTED", "CANCELLED", "COMPLETED"].includes(entry.status) &&
    (profile.role !== "STANDARD_USER" ||
      managesUpcoming(entry, serviceManagerEntityIds) ||
      (Date.parse(entry.startsAt) >= Date.now() &&
        entry.employeeIds.length === 1 &&
        entry.employeeIds[0] === profile.subject))
  );
}
export const dateLabel = (day: string) =>
  new Intl.DateTimeFormat("en-NZ", {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "UTC",
  }).format(new Date(`${day}T12:00Z`));
export const timeLabel = (instant: string) =>
  new Intl.DateTimeFormat("en-NZ", {
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Pacific/Auckland",
  }).format(new Date(instant));
