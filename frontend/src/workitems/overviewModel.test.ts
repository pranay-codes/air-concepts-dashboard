import { describe, expect, it } from "vitest";
import type { Overview, OverviewCycleTime, OverviewItem, OverviewJob } from "./overviewContracts";
import {
  attentionItems,
  decisions,
  owners,
  periodPresets,
  periodProblem,
  slowestStep,
} from "./overviewModel";

const item = (id: string, summary: object = {}) =>
  ({
    summary: { id, daysInStage: 1, late: false, attention: [], ...summary },
  }) as unknown as OverviewItem;
const job = (id: string, completedAt: string): OverviewJob => ({
  entityId: "e",
  entityName: "Entity",
  vworkJobId: id,
  completedAt,
  invoicingStatus: "READY_TO_INVOICE",
  historic: false,
});
const person = (id: string) => ({ owner: { id, displayName: id } });
const data = (overrides: Partial<Overview> = {}) =>
  ({
    stages: [],
    openItems: [],
    openTruncated: false,
    uninvoiced: [],
    uninvoicedTruncated: false,
    unsent: [],
    unsentTruncated: false,
    generatedAt: "2026-12-02T00:00:00Z",
    ...overrides,
  }) as Overview;
const step = (name: OverviewCycleTime["step"], medianDays: number | null) =>
  ({ step: name, medianDays, sampleSize: medianDays === null ? 0 : 8 }) as OverviewCycleTime;

describe("GL-24 Director overview rules", () => {
  it("GL-DIR-02 lists only the decisions that apply, longest wait first", () => {
    const found = decisions(
      data({
        uninvoiced: [job("a", "2026-11-23T00:00:00Z"), job("b", "2026-11-30T00:00:00Z")],
        unsent: [job("c", "2026-11-28T00:00:00Z")],
        openItems: [item("a", { late: true, attention: ["X"] }), item("b", person("p"))],
      }),
    );
    expect(found.map((row) => [row.key, row.count])).toEqual([
      ["uninvoiced", "2"],
      ["unsent", "1"],
      ["flagged", "1"],
      ["late", "1"],
      ["unassigned", "1"],
    ]);
    expect(found[0]!.detail).toBe("Longest wait 9 days");
    expect(found[1]!.detail).toBe("Longest wait 4 days");
  });

  it("GL-DIR-02 says at least when a completed-job list is cut off", () => {
    const [row] = decisions(
      data({ uninvoiced: [job("a", "2026-12-01T00:00:00Z")], uninvoicedTruncated: true }),
    );
    expect(row!.count).toBe("At least 1");
  });

  it("GL-DIR-02 has no decisions when nothing is waiting, late, flagged or unowned", () => {
    expect(decisions(data({ openItems: [item("a", person("p"))] }))).toEqual([]);
  });

  it("GL-DIR-06 says at least when the open list is cut off", () => {
    const [late] = decisions(
      data({ openItems: [item("a", { late: true, ...person("p") })], openTruncated: true }),
    );
    expect(late!.count).toBe("At least 1");
  });

  it("GL-DIR-01 puts flagged then late then longest waiting jobs first", () => {
    const rows = attentionItems([
      item("fine"),
      item("late-new", { late: true, daysInStage: 1 }),
      item("late-old", { late: true, daysInStage: 8 }),
      item("flagged", { attention: ["X"] }),
    ]);
    expect(rows.map((row) => row.summary.id)).toEqual(["flagged", "late-old", "late-new"]);
  });

  it("GL-DIR-01 orders people by jobs needing attention before workload", () => {
    const groups = owners([
      item("1", person("busy")),
      item("2", person("busy")),
      item("3", { late: true, ...person("stuck") }),
      item("4"),
    ]);
    expect(groups.map((g) => [g.name, g.items.length, g.late, g.flagged])).toEqual([
      ["stuck", 1, 1, 0],
      ["busy", 2, 0, 0],
      ["Unassigned", 1, 0, 0],
    ]);
  });

  it("GL-DIR-03 finds the slowest single step and ignores the combined span", () => {
    expect(
      slowestStep([
        step("QUOTE_TO_ACCEPTED", 4),
        step("ACCEPTED_TO_JOB_CREATED", 6),
        step("QUOTE_TO_JOB_CREATED", 20),
      ]),
    ).toBe("ACCEPTED_TO_JOB_CREATED");
    expect(slowestStep([step("QUOTE_TO_ACCEPTED", 0)])).toBeNull();
  });

  it("GL-DIR-03 builds period presets from the Auckland date", () => {
    expect(periodPresets("2027-01-05").map((p) => [p.label, p.period.from, p.period.to])).toEqual([
      ["Last 7 days", "2026-12-30", "2027-01-05"],
      ["Last 30 days", "2026-12-07", "2027-01-05"],
      ["This month", "2027-01-01", "2027-01-05"],
      ["Last month", "2026-12-01", "2026-12-31"],
      ["Last 90 days", "2026-10-08", "2027-01-05"],
    ]);
  });

  it("GL-DIR-03 explains an impossible period", () => {
    expect(periodProblem({ from: "", to: "2026-11-01" })).toMatch(/both/);
    expect(periodProblem({ from: "2026-11-02", to: "2026-11-01" })).toMatch(/on or before/);
    expect(periodProblem({ from: "2025-01-01", to: "2026-11-01" })).toMatch(/366 days/);
    expect(periodProblem({ from: "2026-11-01", to: "2026-11-01" })).toBeNull();
  });
});
