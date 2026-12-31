import { describe, expect, it, vi } from "vitest";
import {
  calendarRange,
  localInput,
  wallTimeCandidates,
  canEdit,
  overlaps,
  conflictingEntryIds,
  navigateDate,
  rangeLabel,
  visibleDays,
  bookingDay,
} from "./calendarModel";

describe("SR-FR-12 the day a request's booking starts on", () => {
  it("is the preferred date unless it is missing or has passed in Auckland", () => {
    vi.useFakeTimers();
    try {
      // 31 December 01:00 in Auckland, still 30 December in UTC.
      vi.setSystemTime(new Date("2026-12-30T12:00:00Z"));
      expect(bookingDay("2027-01-08")).toBe("2027-01-08");
      expect(bookingDay("2026-12-31")).toBe("2026-12-31");
      expect(bookingDay("2026-12-30")).toBe("2027-01-01");
      expect(bookingDay(null)).toBe("2027-01-01");
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("scheduling acceptance rules", () => {
  it("AC-02 highlights conflicts across employee allocations before filtering", () => {
    const entries = [
      {
        id: "one",
        status: "SCHEDULED",
        startsAt: "2026-12-10T08:00Z",
        endsAt: "2026-12-10T11:00Z",
        employeeIds: ["a", "b"],
      },
      {
        id: "two",
        status: "SCHEDULED",
        startsAt: "2026-12-10T09:00Z",
        endsAt: "2026-12-10T10:00Z",
        employeeIds: ["b"],
      },
      {
        id: "adjacent",
        status: "SCHEDULED",
        startsAt: "2026-12-10T11:00Z",
        endsAt: "2026-12-10T12:00Z",
        employeeIds: ["a"],
      },
      {
        id: "cancelled",
        status: "CANCELLED",
        startsAt: "2026-12-10T08:00Z",
        endsAt: "2026-12-10T12:00Z",
        employeeIds: ["a"],
      },
    ];
    expect([...conflictingEntryIds(entries)].sort()).toEqual(["one", "two"]);
  });
  it("AC-01 defaults to a Monday workforce week and bounds month ranges", () => {
    expect(calendarRange("2026-12-10", "Week")).toEqual({ from: "2026-12-07", to: "2026-12-14" });
    expect(calendarRange("2026-12-10", "Month")).toEqual({ from: "2026-11-30", to: "2027-01-11" });
  });
  it("SCHED-CAL-02 Work week shares the Week fetch and draws Monday to Friday", () => {
    expect(calendarRange("2026-12-10", "WorkWeek")).toEqual(calendarRange("2026-12-10", "Week"));
    expect(visibleDays("2026-12-10", "WorkWeek")).toEqual([
      "2026-12-07",
      "2026-12-08",
      "2026-12-09",
      "2026-12-10",
      "2026-12-11",
    ]);
    expect(visibleDays("2026-12-13", "Week")).toHaveLength(7);
    expect(navigateDate("2026-12-10", "WorkWeek", 1)).toBe("2026-12-17");
  });
  it("SCHED-CAL-02 Team is one day and Agenda lists 14 days from the selected date", () => {
    expect(calendarRange("2026-12-10", "Team")).toEqual({ from: "2026-12-10", to: "2026-12-11" });
    expect(calendarRange("2026-12-10", "Agenda")).toEqual({ from: "2026-12-10", to: "2026-12-24" });
    expect(navigateDate("2026-12-10", "Agenda", -1)).toBe("2026-11-26");
    expect(navigateDate("2026-12-31", "Month", 1)).toBe("2027-01-01");
    expect(rangeLabel("2026-12-10", "WorkWeek")).toBe("7 Dec 2026 – 11 Dec 2026");
  });
  it("AC-22 rejects missing NZ times and exposes both offsets in autumn", () => {
    expect(wallTimeCandidates("2026-09-27T02:30")).toEqual([]);
    expect(wallTimeCandidates("2026-04-05T02:30")).toEqual([
      "2026-04-04T13:30:00.000Z",
      "2026-04-04T14:30:00.000Z",
    ]);
    expect(localInput("2026-12-09T19:00:00Z")).toBe("2026-12-10T08:00");
  });
  it("AC-10 treats touching intervals as free", () => {
    expect(
      overlaps("2026-12-10T08:00Z", "2026-12-10T09:00Z", "2026-12-10T09:00Z", "2026-12-10T10:00Z"),
    ).toBe(false);
  });
  it("AC-13 denies standard users shared, other and already-started entries", () => {
    const profile = { subject: "me", role: "STANDARD_USER" as const };
    const entry = { startsAt: "2099-12-10T00:00Z", employeeIds: ["me"], status: "SCHEDULED" };
    expect(canEdit(profile, entry)).toBe(true);
    expect(canEdit(profile, { ...entry, employeeIds: ["me", "other"] })).toBe(false);
    expect(canEdit(profile, { ...entry, employeeIds: ["other"] })).toBe(false);
    expect(canEdit(profile, { ...entry, startsAt: "2000-01-01T00:00Z" })).toBe(false);
  });
});
