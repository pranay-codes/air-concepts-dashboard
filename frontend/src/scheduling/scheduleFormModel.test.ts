import { describe, expect, it } from "vitest";
import {
  durationLabel,
  moveStart,
  nextPeriod,
  periodFromInstants,
  resolvePeriod,
  setDuration,
  setEnd,
} from "./scheduleFormModel";
import { wallInstant } from "./calendarModel";

const base = () =>
  periodFromInstants("one", wallInstant("2099-12-10T08:00"), wallInstant("2099-12-10T09:30"));

describe("work periods", () => {
  it("FR-07 moving the start keeps the duration", () => {
    const moved = moveStart(base(), "2099-12-11", "13:00");
    expect([moved.endDate, moved.endTime]).toEqual(["2099-12-11", "14:30"]);
  });

  it("FR-07 keeps the duration through partially typed values", () => {
    const cleared = moveStart(base(), "", "08:00");
    const retyped = moveStart(cleared, "2099-12-12", "08:00");
    expect(retyped.endDate).toBe("2099-12-12");
  });

  it("FR-07 applies a quick duration, including past midnight", () => {
    const late = moveStart(base(), "2099-12-10", "23:00");
    const result = setDuration(late, 120);
    expect([result.endDate, result.endTime]).toEqual(["2099-12-11", "01:00"]);
  });

  it("FR-07 rejects an end that is not after the start", () => {
    expect(() => resolvePeriod(setEnd(base(), "2099-12-10", "08:00"))).toThrow(
      "End must be after start.",
    );
  });

  it("AC-22 keeps exact stored instants until a time is edited", () => {
    const period = periodFromInstants("one", "2099-12-09T19:00:30Z", "2099-12-09T20:00:45Z");
    expect(resolvePeriod(period)).toEqual({
      startsAt: "2099-12-09T19:00:30Z",
      endsAt: "2099-12-09T20:00:45Z",
    });
  });

  it("AC-22 requires an offset for a newly entered repeated hour", () => {
    const period = setEnd(moveStart(base(), "2026-04-05", "02:30"), "2026-04-05", "04:00");
    expect(() => resolvePeriod(period)).toThrow("Choose which daylight-saving offset applies.");
  });

  it("FR-04 a further period reuses the times on the following day", () => {
    const next = nextPeriod(base(), "two");
    expect(next).toMatchObject({
      id: "two",
      startDate: "2099-12-11",
      startTime: "08:00",
      endDate: "2099-12-11",
      endTime: "09:30",
    });
  });

  it("formats durations", () => {
    expect(durationLabel(30 * 60000)).toBe("30 min");
    expect(durationLabel(60 * 60000)).toBe("1 h");
    expect(durationLabel(150 * 60000)).toBe("2 h 30 min");
  });
});
