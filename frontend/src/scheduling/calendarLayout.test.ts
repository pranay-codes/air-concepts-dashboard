import { describe, expect, it } from "vitest";
import { wallInstant } from "./calendarModel";
import {
  HOUR_PX,
  MIN_EVENT_PX,
  columnHours,
  initialScrollMinutes,
  instantAtMinutes,
  layoutColumn,
  segmentsOn,
} from "./calendarLayout";

const at = (date: string, time: string) => wallInstant(`${date}T${time}`);
const entry = (id: string, start: string, end: string, date = "2026-12-14", endDate = date) => ({
  id,
  startsAt: at(date, start),
  endsAt: at(endDate, end),
});

describe("SCHED-CAL-05 time grid geometry", () => {
  it("positions a commitment by start and duration at 60 px per hour", () => {
    const { placed } = layoutColumn(
      segmentsOn([entry("a", "08:30", "10:00")], "2026-12-14", "wall"),
    );
    expect(placed[0]).toMatchObject({
      top: 8.5 * HOUR_PX,
      height: 1.5 * HOUR_PX,
      lane: 0,
      lanes: 1,
    });
  });
  it("keeps 15-minute commitments readable", () => {
    const { placed } = layoutColumn(
      segmentsOn([entry("a", "13:00", "13:15")], "2026-12-14", "wall"),
    );
    expect(placed[0]!.height).toBe(MIN_EVENT_PX);
    const half = layoutColumn(segmentsOn([entry("b", "13:00", "13:30")], "2026-12-14", "wall"));
    expect(half.placed[0]!.height).toBe(30);
  });
  it("AC-22 draws 25 instant rows on the autumn date and 24 wall rows in week views", () => {
    expect(columnHours("2026-04-05", "instant")).toHaveLength(25);
    expect(columnHours("2026-09-27", "instant")).toHaveLength(23);
    expect(columnHours("2026-04-05", "wall")).toHaveLength(24);
  });
  it("AC-22 snaps to 15 minutes and refuses the missing spring hour", () => {
    expect(instantAtMinutes("2026-12-14", 9 * 60 + 40, "wall")).toBe(at("2026-12-14", "09:30"));
    expect(instantAtMinutes("2026-09-27", 2 * 60 + 15, "wall")).toBeNull();
    // In instant scale the third row on the spring date is 03:00 local.
    expect(instantAtMinutes("2026-09-27", 2 * 60, "instant")).toBe(at("2026-09-27", "03:00"));
  });
  it("scrolls to the working-day start, or near now on today", () => {
    expect(initialScrollMinutes(7, false, 0)).toBe(420);
    expect(initialScrollMinutes(7, true, 14 * 60)).toBe(13 * 60);
    expect(initialScrollMinutes(7, true, 30)).toBe(0);
  });
});

describe("SCHED-CAL-08 overlapping commitments", () => {
  it("places partial and complete overlaps side by side and frees lanes after the cluster", () => {
    const { placed } = layoutColumn(
      segmentsOn(
        [
          entry("long", "08:00", "12:00"),
          entry("inner", "09:00", "10:00"),
          entry("same", "09:00", "10:00"),
          entry("later", "13:00", "14:00"),
        ],
        "2026-12-14",
        "wall",
      ),
    );
    const byId = Object.fromEntries(placed.map((row) => [row.entry.id, row]));
    expect(byId.long).toMatchObject({ lane: 0, lanes: 3 });
    expect(new Set([byId.inner!.lane, byId.same!.lane])).toEqual(new Set([1, 2]));
    expect(byId.later).toMatchObject({ lane: 0, lanes: 1 });
  });
  it("treats touching commitments as separate", () => {
    const { placed } = layoutColumn(
      segmentsOn(
        [entry("a", "08:00", "09:00"), entry("b", "09:00", "10:00")],
        "2026-12-14",
        "wall",
      ),
    );
    expect(placed.map((row) => row.lanes)).toEqual([1, 1]);
  });
  it("collapses lanes beyond the limit into one overflow listing every hidden commitment", () => {
    const many = Array.from({ length: 6 }, (_, i) => entry(`e${i}`, "10:00", "11:00"));
    const { placed, overflow } = layoutColumn(segmentsOn(many, "2026-12-14", "wall"), 3);
    expect(placed).toHaveLength(2);
    expect(overflow).toHaveLength(1);
    expect(overflow[0]!.entries).toHaveLength(4);
    expect(overflow[0]).toMatchObject({ lane: 2, lanes: 3, top: 10 * HOUR_PX });
  });
});

describe("SCHED-CAL-15 multi-day commitments", () => {
  it("splits into a timed start, an all-day middle and a timed end", () => {
    const multi = entry("m", "15:00", "10:00", "2026-12-14", "2026-12-16");
    const first = segmentsOn([multi], "2026-12-14", "wall")[0]!;
    const middle = segmentsOn([multi], "2026-12-15", "wall")[0]!;
    const last = segmentsOn([multi], "2026-12-16", "wall")[0]!;
    expect(first).toMatchObject({
      allDay: false,
      continuesAfter: true,
      startMinutes: 900,
      endMinutes: 1440,
    });
    expect(middle).toMatchObject({ allDay: true, continuesBefore: true, continuesAfter: true });
    expect(last).toMatchObject({
      allDay: false,
      continuesBefore: true,
      startMinutes: 0,
      endMinutes: 600,
    });
    expect(layoutColumn([middle]).placed).toHaveLength(0);
    expect(segmentsOn([multi], "2026-12-17", "wall")).toHaveLength(0);
  });
});
