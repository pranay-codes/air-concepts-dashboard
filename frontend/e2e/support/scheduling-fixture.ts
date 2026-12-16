import type { Page } from "@playwright/test";
import {
  addDays,
  businessDate,
  calendarRange,
  wallInstant,
} from "../../src/scheduling/calendarModel";
import type { ScheduleEmployee, ScheduleEntry } from "../../src/scheduling/contracts";
import { ENTITY_A, ENTITY_B, STAFF_A } from "./green-lane";

/** SCHED-CAL: a busy synthetic week with overlaps, short, long, multi-day and out-of-hours work. */
export const NAMES = [
  "Alex Example",
  "Jay Example",
  "Sam Rivera",
  "Priya Natarajan",
  "Tom Walker",
  "Mere Tane",
  "Upul Silva",
  "Grace Lee",
  "Hemi Parata",
  "Olivia Chen",
  "Noah Brown",
  "Aroha Smith",
];
export const employeeId = (index: number) =>
  index === 0 ? STAFF_A : `00000000-0000-4000-8000-0000000009${String(index).padStart(2, "0")}`;

export function scheduleEmployees(count = 8): ScheduleEmployee[] {
  return NAMES.slice(0, count).map((name, index) => ({
    id: employeeId(index),
    name,
    active: true,
  }));
}

const base: Omit<ScheduleEntry, "id" | "startsAt" | "endsAt" | "employeeIds" | "customerName"> = {
  entityId: ENTITY_A,
  entityName: "First entity",
  kind: "QUOTING",
  jobId: null,
  externalJobId: null,
  contactDetails: "021 000",
  siteAddress: "Auckland",
  description: "Site visit",
  notes: "",
  responsibleId: STAFF_A,
  status: "SCHEDULED",
  quoteItemId: null,
  syncStatus: null,
  syncError: null,
  lastSyncedAt: null,
  externalRef: null,
  version: 0,
  quoteNumber: null,
  xeroQuoteId: null,
  jobStatus: null,
  xeroContactId: null,
  xeroContactName: null,
};

export function busyWeek(): ScheduleEntry[] {
  const monday = calendarRange(businessDate(), "Week").from;
  let n = 0;
  const entry = (
    day: number,
    start: string,
    end: string,
    people: number[],
    customerName: string,
    extra: Partial<ScheduleEntry> = {},
    endDay = day,
  ): ScheduleEntry => ({
    ...base,
    id: `00000000-0000-4000-8000-00000000a${String(n++).padStart(3, "0")}`,
    customerName,
    startsAt: wallInstant(`${addDays(monday, day)}T${start}`),
    endsAt: wallInstant(`${addDays(monday, endDay)}T${end}`),
    employeeIds: people.map(employeeId),
    responsibleId: employeeId(people[0]!),
    ...extra,
  });
  const job = (label: string): Partial<ScheduleEntry> => ({
    kind: "OPERATIONAL",
    jobId: `00000000-0000-4000-8000-00000000b${label}`,
    externalJobId: label,
    description: "Heat pump service",
    syncStatus: "SYNCED",
    jobStatus: "ASSIGNED",
  });
  return [
    entry(0, "08:00", "12:00", [0], "Kiwi Cafe"),
    entry(0, "09:00", "10:00", [0, 1], "Overlapping visit"),
    entry(0, "09:30", "11:00", [2], "Harbour Dental"),
    entry(0, "13:00", "13:15", [3], "Quick call-back"),
    entry(0, "13:00", "13:30", [4], "Thirty minute check"),
    entry(1, "07:30", "16:00", [1, 6], "Northshore Commercial Plant Room", job("104")),
    entry(
      1,
      "10:00",
      "11:30",
      [2],
      "The Extremely Long Customer Name Holdings Limited Partnership",
      { entityId: ENTITY_B, entityName: "Second entity" },
    ),
    entry(1, "10:00", "11:00", [3], "Simultaneous A"),
    entry(1, "10:00", "11:00", [4], "Simultaneous B"),
    entry(1, "10:00", "11:00", [5], "Simultaneous C"),
    entry(2, "06:00", "07:00", [7], "Early start (outside hours)"),
    entry(2, "19:30", "21:00", [0], "Evening callout (outside hours)"),
    entry(2, "08:00", "17:00", [3, 4, 5], "Shopping centre install", job("221")),
    entry(3, "08:00", "17:00", [6], "Multi-day install", job("305"), 4),
    entry(3, "11:00", "12:00", [1], "Awaiting quote visit", { status: "AWAITING_QUOTE" }),
    entry(4, "09:00", "10:30", [2], "Failed sync job", { ...job("412"), syncStatus: "FAILED" }),
    entry(5, "10:00", "12:00", [7], "Saturday maintenance", job("501")),
  ];
}

/** Routes the scheduling API with a mutable synthetic state. */
export async function routeScheduling(
  page: Page,
  employees: ScheduleEmployee[],
  entries: ScheduleEntry[],
) {
  const state = { entries, saves: [] as Record<string, unknown>[] };
  await page.route(/synthetic-api\.example\.invalid\/api\/v1\/service-requests\?/, (route) =>
    route.request().method() === "OPTIONS"
      ? route.fallback()
      : route.fulfill({
          headers: { "Access-Control-Allow-Origin": "*" },
          json: { items: [], more: false, counts: {} },
        }),
  );
  await page.route(
    /synthetic-api\.example\.invalid\/api\/v1\/scheduling(?:[/?].*)?$/,
    async (route) => {
      const request = route.request();
      if (request.method() === "OPTIONS") return route.fallback();
      const path = new URL(request.url()).pathname;
      let result: unknown;
      if (path.endsWith("choices")) result = { items: [], page: 1, more: false };
      else if (
        path.endsWith("assigned") ||
        path.endsWith("preparation-tasks") ||
        path.endsWith("contacts")
      )
        result = [];
      else if (request.method() === "PUT") {
        const body = request.postDataJSON();
        state.saves.push(body);
        result = {
          saved: true,
          entry: { ...state.entries[0], ...body },
          conflicts: [],
          acknowledgement: null,
        };
      } else if (path.match(/\/scheduling\/[^/]+$/))
        result = state.entries.find((e) => e.id === path.split("/").at(-1));
      else result = { entries: state.entries, employees, truncated: false };
      await route.fulfill({ headers: { "Access-Control-Allow-Origin": "*" }, json: result });
    },
  );
  return state;
}
