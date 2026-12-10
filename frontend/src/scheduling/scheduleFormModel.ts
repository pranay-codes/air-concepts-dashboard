import {
  addDays,
  localInput,
  offsetForInstant,
  overlaps,
  wallInstant,
  wallTimeCandidates,
} from "./calendarModel";
import type { ScheduleEntry } from "./contracts";

/** One editable work period. Wall-clock values are Pacific/Auckland. */
export type WorkPeriod = {
  id: string;
  startDate: string;
  startTime: string;
  endDate: string;
  endTime: string;
  startOffset: number;
  endOffset: number;
  /** The exact supplied instant, kept (with its seconds and DST occurrence) until edited. */
  startInstant: string | null;
  endInstant: string | null;
};

export function periodFromInstants(id: string, startsAt: string, endsAt: string): WorkPeriod {
  const [startDate = "", startTime = ""] = localInput(startsAt).split("T");
  const [endDate = "", endTime = ""] = localInput(endsAt).split("T");
  return {
    id,
    startDate,
    startTime,
    endDate,
    endTime,
    startOffset: offsetForInstant(startsAt),
    endOffset: offsetForInstant(endsAt),
    startInstant: startsAt,
    endInstant: endsAt,
  };
}

/** Wall-clock arithmetic only; the zone is applied when the period is resolved. */
const naive = (date: string, time: string) => Date.parse(`${date}T${time}:00Z`);
const wall = (value: number) => new Date(value).toISOString().slice(0, 16).split("T");

export function setEnd(period: WorkPeriod, endDate: string, endTime: string): WorkPeriod {
  return { ...period, endDate, endTime, endInstant: null, endOffset: -1 };
}

/** Moving the start moves the end with it, so the duration is not re-entered. */
export function moveStart(period: WorkPeriod, startDate: string, startTime: string): WorkPeriod {
  const next = { ...period, startDate, startTime, startInstant: null, startOffset: -1 };
  const end =
    naive(period.endDate, period.endTime) +
    naive(startDate, startTime) -
    naive(period.startDate, period.startTime);
  if (Number.isFinite(end)) {
    const [endDate = "", endTime = ""] = wall(end);
    return endDate === period.endDate && endTime === period.endTime
      ? next
      : { ...next, ...setEnd(next, endDate, endTime) };
  }
  // A date part is momentarily empty while typing: a same-day period stays on one day.
  return period.endDate === period.startDate && startDate !== period.startDate
    ? setEnd(next, startDate, period.endTime)
    : next;
}

export function setDuration(period: WorkPeriod, minutes: number): WorkPeriod {
  const start = naive(period.startDate, period.startTime);
  if (!Number.isFinite(start)) return period;
  const [endDate = "", endTime = ""] = wall(start + minutes * 60000);
  return setEnd(period, endDate, endTime);
}

function instant(date: string, time: string, offset: number): string {
  if (!date || !time) throw new Error("Enter the date, start time and end time.");
  const value = `${date}T${time}`;
  if (wallTimeCandidates(value).length > 1 && offset === -1)
    throw new Error("Choose which daylight-saving offset applies.");
  return wallInstant(value, offset);
}

export function resolvePeriod(period: WorkPeriod): { startsAt: string; endsAt: string } {
  const startsAt =
    period.startInstant ?? instant(period.startDate, period.startTime, period.startOffset);
  const endsAt = period.endInstant ?? instant(period.endDate, period.endTime, period.endOffset);
  if (Date.parse(endsAt) <= Date.parse(startsAt)) throw new Error("End must be after start.");
  return { startsAt, endsAt };
}

export const startsInPast = (instant: string) => Date.parse(instant) < Date.now();

export function tryResolvePeriod(period: WorkPeriod) {
  try {
    return resolvePeriod(period);
  } catch {
    return null;
  }
}

/** A further visit: same times on the following day. */
export function nextPeriod(previous: WorkPeriod, id: string): WorkPeriod {
  const following = (date: string) => (date ? addDays(date, 1) : "");
  return {
    ...previous,
    id,
    startDate: following(previous.startDate),
    endDate: following(previous.endDate),
    startOffset: -1,
    endOffset: -1,
    startInstant: null,
    endInstant: null,
  };
}

export function durationLabel(milliseconds: number): string {
  const minutes = Math.round(milliseconds / 60000);
  const hours = Math.floor(minutes / 60);
  return [hours ? `${hours} h` : "", minutes % 60 ? `${minutes % 60} min` : ""]
    .filter(Boolean)
    .join(" ");
}

/** The distinct calendar date ranges ("from/to", exclusive end, at most 42 days) covering periods. */
export function commitmentRanges(periods: { startsAt: string; endsAt: string }[]): string {
  const ranges = periods.map(({ startsAt, endsAt }) => {
    const from = localInput(startsAt).slice(0, 10);
    const to = addDays(localInput(endsAt).slice(0, 10), 1);
    const limit = addDays(from, 42);
    return `${from}/${to < limit ? to : limit}`;
  });
  return [...new Set(ranges)].sort().join(",");
}

/** Recorded commitments per employee that overlap any of the proposed periods. */
export function overlapsByEmployee(
  entries: ScheduleEntry[],
  periods: { startsAt: string; endsAt: string }[],
  excludeIds: Set<string>,
): Map<string, ScheduleEntry[]> {
  const result = new Map<string, ScheduleEntry[]>();
  for (const entry of entries) {
    if (entry.status === "CANCELLED" || excludeIds.has(entry.id)) continue;
    if (!periods.some((p) => overlaps(p.startsAt, p.endsAt, entry.startsAt, entry.endsAt)))
      continue;
    for (const employee of entry.employeeIds)
      result.set(employee, [...(result.get(employee) ?? []), entry]);
  }
  return result;
}
