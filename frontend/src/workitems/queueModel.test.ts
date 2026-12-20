import { describe, expect, it } from "vitest";
import type { PreparationTask, ScheduleEntry } from "../scheduling/contracts";
import type { RecordLink, RequestSummary } from "../servicerequests/contracts";
import { summary } from "../servicerequests/testData";
import type { VworkJob } from "../vworkjobs/contracts";
import type { WorkItem } from "./contracts";
import { buildQueue, byUrgency, inView, urgency, type Sources } from "./queueModel";

const now = new Date("2026-12-20T00:00:00Z"); // 20 Dec, 1 pm in Auckland

const request = (patch: Partial<RequestSummary>): RequestSummary => ({ ...summary, ...patch });
const visit = (id: string, startsAt: string, patch: object = {}) =>
  ({
    id,
    entityId: "a",
    entityName: "Services",
    kind: "QUOTING",
    customerName: "Kiwi Cafe",
    startsAt,
    endsAt: new Date(Date.parse(startsAt) + 3600000).toISOString(),
    serviceRequestId: "r1",
    serviceRequestReference: "SR-0001",
    ...patch,
  }) as unknown as ScheduleEntry;
const task = (patch: object = {}) =>
  ({
    entryId: "p1",
    entityId: "a",
    entityName: "Services",
    customerName: "Kiwi Cafe",
    startsAt: "2026-12-18T00:00:00Z",
    serviceRequestId: "r1",
    requestReference: "SR-0001",
    ...patch,
  }) as unknown as PreparationTask;
const queue = (patch: Partial<Sources>) =>
  buildQueue({
    requests: [],
    links: [],
    appointments: [],
    preparation: [],
    jobs: [],
    quotes: [],
    today: "2026-12-20",
    now,
    ...patch,
  });

describe("UI-002 My Work queue", () => {
  it("ranks an ended visit as overdue, then today's, then upcoming", () => {
    const rows = queue({
      appointments: [
        visit("later", "2026-12-24T00:00:00Z"),
        visit("today", "2026-12-20T03:00:00Z"),
        visit("past", "2026-12-17T06:00:00Z"),
      ],
    }).sort(byUrgency);
    expect(rows.map((row) => row.key)).toEqual([
      "appointment:past",
      "appointment:today",
      "appointment:later",
    ]);
    expect(rows.map((row) => [row.overdue, row.today, row.upcoming])).toEqual([
      [true, false, false],
      [false, true, false],
      [false, false, true],
    ]);
    expect(rows[0]!.problems[0]).toMatch(/not completed/);
    expect(rows.filter((row) => inView(row, "ACTION"))).toHaveLength(2);
    expect(rows.filter((row) => inView(row, "LATER"))).toHaveLength(1);
  });

  it("folds a request into the row for the same step and keeps its urgency", () => {
    const rows = queue({
      requests: [request({ nextAction: "COMPLETE_VISIT", flags: ["OVERDUE"] })],
      appointments: [visit("one", "2026-12-24T00:00:00Z"), visit("two", "2026-12-28T00:00:00Z")],
    });
    expect(rows.map((row) => row.key)).toEqual(["appointment:one", "appointment:two"]);
    expect(rows[0]).toMatchObject({ overdue: true, request: { label: "SR-0001" } });
    expect(rows[1]!.overdue).toBe(false);
  });

  it("keeps a request whose next action is a different step, or in another entity", () => {
    expect(
      queue({
        requests: [request({ nextAction: "SCHEDULE_JOB" })],
        preparation: [task()],
      }),
    ).toHaveLength(2);
    expect(
      queue({
        requests: [request({ nextAction: "PREPARE_QUOTE", entityId: "b" })],
        preparation: [task()],
      }),
    ).toHaveLength(2);
    expect(
      queue({ requests: [request({ nextAction: "PREPARE_QUOTE" })], preparation: [task()] }),
    ).toHaveLength(1);
  });

  it("merges quote and invoicing work through the request's record links", () => {
    const item = {
      id: "q1",
      entityId: "a",
      entityName: "Services",
      quoteNumber: "QU-1",
      nextAction: "FOLLOW_UP",
      stage: "QUOTED",
      attention: [],
      flags: [],
      late: false,
      daysInStage: 1,
      stageEnteredAt: "2026-12-19T00:00:00Z",
    } as unknown as WorkItem;
    const job = {
      id: "8001",
      entityId: "a",
      entityName: "Services",
      vworkStatus: "COMPLETED",
      nextAction: "READY_TO_INVOICE",
    } as unknown as VworkJob;
    const link = (type: string, recordId: string, externalId: string, requestId: string) =>
      ({ type, recordId, externalId, requestId, reference: "SR-0001" }) as unknown as RecordLink;
    const rows = queue({
      requests: [
        request({ id: "r1", nextAction: "FOLLOW_UP_QUOTE" }),
        request({ id: "r2", nextAction: "CREATE_INVOICE" }),
      ],
      links: [link("QUOTE", "q1", "q1", "r1"), link("JOB", "uuid", "8001", "r2")],
      quotes: [{ item, category: "ACTION", order: 0 }],
      jobs: [job],
    });
    expect(rows.map((row) => row.key).sort()).toEqual(["invoicing:a:8001", "quote:q1"]);
  });

  it("marks a failed draft quote as blocked and a queued one as waiting on Xero", () => {
    const [failed] = queue({ preparation: [task({ draftQuoteStatus: "FAILED" })] });
    expect(failed).toMatchObject({ blocked: true, waiting: false });
    expect(failed!.problems[0]).toMatch(/could not be created.*Xero connection/);
    expect(urgency(failed!)).toBe(0);
    const [queued] = queue({ preparation: [task({ draftQuoteStatus: "QUEUED" })] });
    expect(queued).toMatchObject({ blocked: false, waiting: true });
    expect(inView(queued!, "ACTION")).toBe(false);
  });
  it("UI-003 shows the service request reference on invoicing work, and leaves unlinked jobs standalone", () => {
    const job = (id: string) =>
      ({
        id,
        entityId: "a",
        entityName: "Services",
        vworkStatus: "COMPLETED",
        nextAction: "READY_TO_INVOICE",
      }) as unknown as VworkJob;
    const link = {
      type: "JOB",
      recordId: "uuid",
      externalId: "8001",
      requestId: "r9",
      reference: "SR-0009",
    } as unknown as RecordLink;
    const rows = queue({ links: [link], jobs: [job("8001"), job("8002")] });
    expect(rows.find((row) => row.key === "invoicing:a:8001")!.request).toEqual({
      id: "r9",
      label: "SR-0009",
    });
    expect(rows.find((row) => row.key === "invoicing:a:8002")!.request).toBeUndefined();
  });
});
