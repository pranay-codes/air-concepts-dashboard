import { isRecord } from "../api/client";
import { isUuid } from "../api/contracts";
import type { components } from "../api/generated/schema";
import { isWorkItem, type WorkItem } from "./contracts";

type Schemas = components["schemas"];
export type OverviewItem = Omit<Schemas["OverviewItem"], "summary"> & { summary: WorkItem };
/** A completed vWork job waiting on finance. It may have no quote, so it is not a work item. */
export type OverviewJob = {
  entityId: string;
  entityName: string;
  vworkJobId: string;
  reference?: string;
  customerName?: string;
  completedAt?: string;
  invoicingStatus: string;
  historic: boolean;
  owner?: { id: string; displayName: string };
  invoiceNumber?: string;
  invoiceId?: string;
};
export type OverviewMoney = Schemas["OverviewMoney"] & { amount: string };
export type OverviewStageTotal = {
  stage: WorkItem["stage"];
  count: number;
  totals: OverviewMoney[];
};
export type OverviewClosedTotal = Required<Schemas["OverviewClosedTotal"]>;
export type OverviewCycleTime = Required<
  Omit<Schemas["OverviewCycleTime"], "medianDays" | "averageDays">
> & { medianDays?: number | null; averageDays?: number | null };
export type OverviewPersonCount = { id?: string; name: string; count: number };
export type Overview = {
  generatedAt: string;
  from: string;
  to: string;
  stages: OverviewStageTotal[];
  closed: OverviewClosedTotal[];
  openItems: OverviewItem[];
  openTruncated: boolean;
  uninvoiced: OverviewJob[];
  uninvoicedTruncated: boolean;
  unsent: OverviewJob[];
  unsentTruncated: boolean;
  cycleTimes: OverviewCycleTime[];
  completedTotal: number;
  completedByTechnician: OverviewPersonCount[];
};

const count = (v: unknown) => typeof v === "number" && Number.isSafeInteger(v) && v >= 0;
const days = (v: unknown) =>
  v === undefined || v === null || (typeof v === "number" && Number.isFinite(v) && v >= 0);
const date = (v: unknown) => typeof v === "string" && /^\d{4}-\d{2}-\d{2}$/.test(v);
const optionalText = (v: unknown) => v === undefined || typeof v === "string";
const list = (v: unknown, each: (row: Record<string, unknown>) => boolean) =>
  Array.isArray(v) && v.every((row: unknown) => isRecord(row) && each(row));
const money = (v: unknown) =>
  list(
    v,
    (m) =>
      optionalText(m.currency) &&
      typeof m.amount === "string" &&
      /^[+-]?\d+(?:\.\d+)?$/.test(m.amount),
  );
const items = (v: unknown) => list(v, (item) => isWorkItem(item.summary));
const jobs = (v: unknown) =>
  list(
    v,
    (job) =>
      typeof job.entityId === "string" &&
      typeof job.entityName === "string" &&
      typeof job.vworkJobId === "string" &&
      /^[A-Za-z0-9_-]{1,120}$/.test(job.vworkJobId) &&
      typeof job.invoicingStatus === "string" &&
      typeof job.historic === "boolean" &&
      optionalText(job.reference) &&
      optionalText(job.customerName) &&
      optionalText(job.completedAt) &&
      optionalText(job.invoiceNumber) &&
      (job.invoiceId === undefined || isUuid(job.invoiceId)),
  );
const people = (v: unknown) => list(v, (p) => typeof p.name === "string" && count(p.count));

export function isOverview(v: unknown): v is Overview {
  if (!isRecord(v)) return false;
  return (
    typeof v.generatedAt === "string" &&
    date(v.from) &&
    date(v.to) &&
    list(v.stages, (s) => typeof s.stage === "string" && count(s.count) && money(s.totals)) &&
    list(v.closed, (c) => typeof c.reason === "string" && count(c.count)) &&
    items(v.openItems) &&
    jobs(v.uninvoiced) &&
    jobs(v.unsent) &&
    [v.openTruncated, v.uninvoicedTruncated, v.unsentTruncated].every(
      (flag) => typeof flag === "boolean",
    ) &&
    list(
      v.cycleTimes,
      (c) =>
        typeof c.step === "string" &&
        days(c.medianDays) &&
        days(c.averageDays) &&
        [c.sampleSize, c.excludedBackfilled, c.excludedNoStart, c.excludedOutOfOrder].every(count),
    ) &&
    count(v.completedTotal) &&
    people(v.completedByTechnician)
  );
}
