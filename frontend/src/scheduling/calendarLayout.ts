import { addDays, localInput, wallInstant } from "./calendarModel";

/** SCHED-CAL-05: about 60 px per hour, with 15-minute snapping. */
export const HOUR_PX = 60;
export const SNAP_MINUTES = 15;
/** A 15-minute commitment stays readable and clickable. */
export const MIN_EVENT_PX = 20;

export type Interval = { id: string; startsAt: string; endsAt: string };

/** Local-midnight instants that bound an Auckland calendar date. */
export function dayBounds(date: string): { start: number; end: number } {
  return {
    start: Date.parse(wallInstant(`${date}T00:00`)),
    end: Date.parse(wallInstant(`${addDays(date, 1)}T00:00`)),
  };
}

/**
 * Vertical geometry of a time-grid column. "instant" draws real elapsed time, so a DST date has 23 or 25
 * rows and the repeated autumn hour appears twice (Day and Team views). "wall" draws 24 wall-clock rows so
 * several date columns share one gutter (Week views); the repeated hour then shares its wall-clock rows.
 */
export type GridScale = "instant" | "wall";
export function columnHours(date: string, scale: GridScale): string[] {
  if (scale === "wall")
    return Array.from({ length: 24 }, (_, hour) => `${date}T${String(hour).padStart(2, "0")}:00`);
  const { start, end } = dayBounds(date);
  return Array.from({ length: Math.round((end - start) / 3600000) }, (_, i) =>
    new Date(start + i * 3600000).toISOString(),
  );
}
/** Minutes from the top of a column to an instant inside that column's date. */
export function minutesInColumn(date: string, instant: number, scale: GridScale): number {
  const { start, end } = dayBounds(date);
  const clamped = Math.min(end, Math.max(start, instant));
  if (scale === "instant") return (clamped - start) / 60000;
  if (clamped === end) return 24 * 60;
  const local = localInput(new Date(clamped).toISOString());
  return Number(local.slice(11, 13)) * 60 + Number(local.slice(14, 16));
}
export const columnMinutes = (date: string, scale: GridScale) =>
  scale === "wall" ? 24 * 60 : (dayBounds(date).end - dayBounds(date).start) / 60000;

/** The instant at a column offset, snapped down to 15 minutes. Returns null for a missing spring hour. */
export function instantAtMinutes(date: string, minutes: number, scale: GridScale): string | null {
  const snapped = Math.max(0, Math.floor(minutes / SNAP_MINUTES) * SNAP_MINUTES);
  if (scale === "instant")
    return new Date(
      dayBounds(date).start + Math.min(snapped, columnMinutes(date, scale)) * 60000,
    ).toISOString();
  if (snapped >= 24 * 60) return wallInstant(`${addDays(date, 1)}T00:00`);
  try {
    return wallInstant(
      `${date}T${String(Math.floor(snapped / 60)).padStart(2, "0")}:${String(snapped % 60).padStart(2, "0")}`,
    );
  } catch {
    return null;
  }
}

/** A commitment's part on one date. Segments that fill the whole date are drawn as all-day banners. */
export type Segment<T extends Interval> = {
  entry: T;
  date: string;
  allDay: boolean;
  continuesBefore: boolean;
  continuesAfter: boolean;
  startMinutes: number;
  endMinutes: number;
};
export function segmentsOn<T extends Interval>(
  entries: T[],
  date: string,
  scale: GridScale,
): Segment<T>[] {
  const { start, end } = dayBounds(date);
  const result: Segment<T>[] = [];
  for (const entry of entries) {
    const from = Date.parse(entry.startsAt);
    const to = Date.parse(entry.endsAt);
    if (!(from < end && start < to)) continue;
    result.push({
      entry,
      date,
      allDay: from <= start && to >= end,
      continuesBefore: from < start,
      continuesAfter: to > end,
      startMinutes: minutesInColumn(date, from, scale),
      endMinutes: minutesInColumn(date, to, scale),
    });
  }
  return result;
}

export type Placed<T extends Interval> = Segment<T> & {
  top: number;
  height: number;
  lane: number;
  lanes: number;
};
export type Overflow<T extends Interval> = {
  top: number;
  lane: number;
  lanes: number;
  entries: T[];
};

/**
 * SCHED-CAL-08: pack overlapping segments into side-by-side lanes per cluster of mutually overlapping
 * commitments. Lanes beyond maxLanes collapse into one "+N more" marker at the first hidden segment.
 */
export function layoutColumn<T extends Interval>(
  segments: Segment<T>[],
  maxLanes = Number.POSITIVE_INFINITY,
): { placed: Placed<T>[]; overflow: Overflow<T>[] } {
  const rows = segments
    .filter((segment) => !segment.allDay)
    .map((segment) => {
      const top = (segment.startMinutes / 60) * HOUR_PX;
      return {
        ...segment,
        top,
        height: Math.max(
          MIN_EVENT_PX,
          ((segment.endMinutes - segment.startMinutes) / 60) * HOUR_PX,
        ),
        lane: 0,
        lanes: 1,
      };
    })
    .sort((a, b) => a.top - b.top || b.height - a.height || a.entry.id.localeCompare(b.entry.id));
  const placed: Placed<T>[] = [];
  const overflow: Overflow<T>[] = [];
  let cluster: Placed<T>[] = [];
  let laneEnds: number[] = [];
  let clusterEnd = -1;
  const close = () => {
    const lanes = laneEnds.length;
    if (lanes <= maxLanes) {
      cluster.forEach((row) => {
        row.lanes = lanes;
        placed.push(row);
      });
    } else {
      const shown = Math.max(1, maxLanes - 1);
      const hidden = cluster.filter((row) => row.lane >= shown);
      cluster
        .filter((row) => row.lane < shown)
        .forEach((row) => {
          row.lanes = maxLanes;
          placed.push(row);
        });
      overflow.push({
        top: Math.min(...hidden.map((row) => row.top)),
        lane: shown,
        lanes: maxLanes,
        entries: hidden.map((row) => row.entry),
      });
    }
    cluster = [];
    laneEnds = [];
    clusterEnd = -1;
  };
  for (const row of rows) {
    if (cluster.length && row.top >= clusterEnd) close();
    const free = laneEnds.findIndex((value) => value <= row.top);
    row.lane = free < 0 ? laneEnds.length : free;
    laneEnds[row.lane] = row.top + row.height;
    clusterEnd = Math.max(clusterEnd, row.top + row.height);
    cluster.push(row);
  }
  if (cluster.length) close();
  return { placed, overflow };
}

/** Pixel offset for the initial scroll: the working-day start, or an hour before now when today is shown. */
export function initialScrollMinutes(
  workStartHour: number,
  showsToday: boolean,
  nowMinutes: number,
): number {
  return showsToday ? Math.max(0, nowMinutes - 60) : workStartHour * 60;
}
