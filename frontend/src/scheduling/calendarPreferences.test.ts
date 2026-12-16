import { describe, expect, it } from "vitest";
import { DEFAULT_PREFERENCES, readPreferences, writePreferences } from "./calendarPreferences";

function memoryStorage(): Storage {
  const values = new Map<string, string>();
  return {
    get length() {
      return values.size;
    },
    clear: () => values.clear(),
    getItem: (key) => values.get(key) ?? null,
    key: (index) => [...values.keys()][index] ?? null,
    removeItem: (key) => void values.delete(key),
    setItem: (key, value) => void values.set(key, value),
  };
}

describe("SCHED-CAL-04 SCHED-CAL-06 calendar preferences", () => {
  it("defaults to all employees and 07:00–19:00 working hours with no stored view", () => {
    expect(readPreferences("me", memoryStorage())).toEqual({
      ...DEFAULT_PREFERENCES,
      view: undefined,
    });
    expect(DEFAULT_PREFERENCES).toMatchObject({ workStartHour: 7, workEndHour: 19 });
  });
  it("remembers the view, employee selection, entity and hours per signed-in user", () => {
    const storage = memoryStorage();
    writePreferences(
      "me",
      {
        view: "Agenda",
        employeeMode: "selected",
        selectedEmployeeIds: ["a", "b"],
        entityId: "entity-1",
        workStartHour: 6,
        workEndHour: 22,
      },
      storage,
    );
    expect(readPreferences("me", storage)).toMatchObject({
      view: "Agenda",
      employeeMode: "selected",
      selectedEmployeeIds: ["a", "b"],
      workStartHour: 6,
      workEndHour: 22,
    });
    expect(readPreferences("someone-else", storage).view).toBeUndefined();
  });
  it("discards corrupted or invalid values", () => {
    const storage = memoryStorage();
    storage.setItem("air-concepts.scheduling-calendar.v1:me", "{not json");
    expect(readPreferences("me", storage)).toMatchObject(DEFAULT_PREFERENCES);
    storage.setItem(
      "air-concepts.scheduling-calendar.v1:me",
      JSON.stringify({
        view: "Year",
        employeeMode: "x",
        workStartHour: 20,
        workEndHour: 8,
        selectedEmployeeIds: [1],
      }),
    );
    expect(readPreferences("me", storage)).toMatchObject({
      ...DEFAULT_PREFERENCES,
      view: undefined,
    });
  });
});
