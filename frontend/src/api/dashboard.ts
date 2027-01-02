import { isPreparation } from "../servicerequests/contracts";
import { isQuoteDocument, type QuoteDocumentSave } from "../quotes/document";
import type { QuoteLineDraft } from "../quotes/lines";
import { ApiClient, ApiError, isRecord } from "./client";
import * as c from "./contracts";
import * as f from "../forecast/contracts";
import * as w from "../workitems/contracts";
import * as v from "../vworkjobs/contracts";
import * as s from "../scheduling/contracts";
import { ServiceRequestApi } from "../servicerequests/api";
import { isOverview, type Overview } from "../workitems/overviewContracts";
import type { components } from "./generated/schema";
import {
  isEffectiveModules,
  isPermissionMatrix,
  type PermissionChange,
} from "../settings/permissionContracts";

export type DispatchWorker = { employeeId: string; employeeName: string; workerId?: string | null };
function isDispatchWorkers(value: unknown): value is DispatchWorker[] {
  return (
    Array.isArray(value) &&
    value.every(
      (row) =>
        isRecord(row) &&
        typeof row.employeeId === "string" &&
        typeof row.employeeName === "string" &&
        (row.workerId == null || typeof row.workerId === "string"),
    )
  );
}

export type ForecastHighlightColour = "NONE" | "RED" | "YELLOW" | "GREEN";
export type ForecastGrid = Omit<components["schemas"]["Grid"], "entityId" | "months" | "rows"> & {
  entityId: string;
  companyNotes: Record<string, string>;
  /** Row key to month to colour. */
  highlights: Record<string, Record<string, Exclude<ForecastHighlightColour, "NONE">>>;
  months: {
    month: string;
    available: boolean;
    generatedAt: string | null;
    moneyIn: string | null;
    moneyOut: string | null;
    staffingExpenses: string | null;
    opening: string | null;
    closing: string | null;
    openingSource: string | null;
    openingNote: string | null;
  }[];
  rows: {
    direction: "IN" | "OUT";
    contact: string;
    company: string;
    amounts: Record<string, string>;
    companyAmounts: Record<string, string>;
    documentId: string;
    note: string | null;
    source: "DOCUMENT" | "MANUAL" | "COMPANY";
    positionBefore: string | null;
    paidAmounts: Record<string, string>;
    overdue: boolean;
    settled: boolean;
  }[];
};
function isForecastGrid(value: unknown): value is ForecastGrid {
  return (
    isRecord(value) &&
    typeof value.entityId === "string" &&
    isRecord(value.companyNotes) &&
    Object.values(value.companyNotes).every((note) => typeof note === "string") &&
    isRecord(value.highlights) &&
    Object.values(value.highlights).every(
      (months) =>
        isRecord(months) &&
        Object.values(months).every((c) => c === "RED" || c === "YELLOW" || c === "GREEN"),
    ) &&
    Array.isArray(value.months) &&
    value.months.length === 8 &&
    value.months.every(
      (m: unknown) =>
        isRecord(m) &&
        typeof m.month === "string" &&
        typeof m.available === "boolean" &&
        (m.generatedAt === null || typeof m.generatedAt === "string") &&
        (m.openingSource === null ||
          m.openingSource === "ENTERED" ||
          m.openingSource === "CARRIED_FORWARD") &&
        (m.openingNote === null || typeof m.openingNote === "string") &&
        [m.moneyIn, m.moneyOut, m.staffingExpenses, m.opening, m.closing].every(
          (value) => value === null || f.money(value),
        ),
    ) &&
    Array.isArray(value.rows) &&
    value.rows.every(
      (r: unknown) =>
        isRecord(r) &&
        (r.direction === "IN" || r.direction === "OUT") &&
        typeof r.contact === "string" &&
        typeof r.company === "string" &&
        typeof r.documentId === "string" &&
        (r.note === null || typeof r.note === "string") &&
        (r.source === "DOCUMENT" || r.source === "MANUAL" || r.source === "COMPANY") &&
        (r.positionBefore === null || typeof r.positionBefore === "string") &&
        isRecord(r.amounts) &&
        Object.values(r.amounts).every(f.money) &&
        isRecord(r.companyAmounts) &&
        Object.values(r.companyAmounts).every(f.money) &&
        isRecord(r.paidAmounts) &&
        Object.values(r.paidAmounts).every(f.money) &&
        typeof r.overdue === "boolean" &&
        typeof r.settled === "boolean",
    )
  );
}
function id(value: string): string {
  if (!c.isUuid(value)) throw new ApiError(400, "INVALID_REQUEST");
  return encodeURIComponent(value);
}
/** vWork job IDs are provider identifiers, not UUIDs. */
function jobKey(value: string): string {
  if (!/^[A-Za-z0-9_-]{1,120}$/.test(value)) throw new ApiError(400, "INVALID_REQUEST");
  return encodeURIComponent(value);
}
const root = (entity: string) => `/api/v1/entities/${id(entity)}`;
const document = (entity: string, invoice: string) => `${root(entity)}/invoices/${id(invoice)}`;
function isOpening(value: unknown): value is { openingBalance: string; source?: string } {
  return isRecord(value) && f.money(value.openingBalance);
}
/** The calendar year of a YYYY-MM month string. */
export function yearOf(month: string): number {
  return Number(month.slice(0, 4));
}

function matchesPeriod(rows: f.ForecastMonth[], start: string): boolean {
  const [year = "0", month = "1"] = start.split("-");
  return (
    rows.length === 12 &&
    rows.every(
      (row, index) =>
        row.month ===
        new Date(Date.UTC(Number(year), Number(month) - 1 + index, 1)).toISOString().slice(0, 7),
    )
  );
}

/** Typed feature interface. All tenant selection and financial calculations remain on the backend. */
export class DashboardApi {
  /** Service request calls. Screens that use them are hidden when this is absent. */
  readonly serviceRequests?: ServiceRequestApi;
  constructor(private readonly client: ApiClient) {
    this.serviceRequests = new ServiceRequestApi(client);
  }
  searchScheduleContacts(entityId: string, search: string, signal?: AbortSignal) {
    return this.client.json(
      `/api/v1/scheduling/contacts?${new URLSearchParams({ entityId, search })}`,
      s.isContactOptions,
      signal,
    );
  }
  resolveScheduleContact(entityId: string, contactId: string, signal?: AbortSignal) {
    return this.client.json("/api/v1/scheduling/contacts/resolve", s.isContactDetails, signal, {
      method: "POST",
      body: { entityId, contactId },
    });
  }
  scheduleCalendar(from: string, to: string, signal?: AbortSignal) {
    return this.client.json(
      `/api/v1/scheduling?${new URLSearchParams({ from, to })}`,
      s.isCalendar,
      signal,
    );
  }
  scheduleEntry(id: string, signal?: AbortSignal) {
    return this.client.json(`/api/v1/scheduling/${encodeURIComponent(id)}`, s.isEntry, signal);
  }
  scheduleChoices(
    entityId: string,
    type: "JOBS" | "UNSCHEDULED" | "QUOTES",
    search: string,
    page: number,
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `/api/v1/scheduling/choices?${new URLSearchParams({ ...(entityId ? { entityId } : {}), type, search, page: String(page) })}`,
      s.isChoices,
      signal,
    );
  }
  saveSchedule(id: string, body: s.ScheduleDraft) {
    return this.client.json(`/api/v1/scheduling/${encodeURIComponent(id)}`, s.isSave, undefined, {
      method: "PUT",
      body,
    });
  }
  /** FR-01: creates the vWork job of a saved booking that has none. */
  createScheduledVworkJob(id: string) {
    return this.client.json(
      `/api/v1/scheduling/${encodeURIComponent(id)}/vwork-job`,
      s.isEntry,
      undefined,
      { method: "POST" },
    );
  }
  scheduleAction(
    id: string,
    action: "complete" | "quote" | "cancel",
    version: number,
    quoteItemId?: string,
    assessment?: s.VisitCompletion,
  ) {
    return this.client.json(
      `/api/v1/scheduling/${encodeURIComponent(id)}/${action}`,
      s.isEntry,
      undefined,
      { method: "POST", body: { version, quoteItemId, ...assessment } },
    );
  }
  /** QP-03: the quote details saved for a visit on a service request. */
  visitQuotePreparation(id: string, signal?: AbortSignal) {
    return this.client.json(
      `/api/v1/scheduling/${encodeURIComponent(id)}/quote-preparation`,
      isPreparation,
      signal,
    );
  }
  saveVisitQuotePreparation(id: string, body: { version: number; lines: QuoteLineDraft[] }) {
    return this.client.json(
      `/api/v1/scheduling/${encodeURIComponent(id)}/quote-preparation`,
      isPreparation,
      undefined,
      { method: "PUT", body },
    );
  }
  /** QV-03: the quote and its lines, read from Xero. */
  quoteDocument(entity: string, item: string, signal?: AbortSignal) {
    return this.client.json(
      `/api/v1/entities/${encodeURIComponent(entity)}/work-items/${encodeURIComponent(item)}/quote-document`,
      isQuoteDocument,
      signal,
    );
  }
  /** QV-04: writes a draft quote's lines and expiry date to Xero. */
  saveQuoteDocument(entity: string, item: string, body: QuoteDocumentSave) {
    return this.client.json(
      `/api/v1/entities/${encodeURIComponent(entity)}/work-items/${encodeURIComponent(item)}/quote-document`,
      isQuoteDocument,
      undefined,
      { method: "PUT", body },
    );
  }
  /** DEF-005: the entity's vWork templates, offered as the job type when a visit needs a quote. */
  scheduleVworkTemplates(entityId: string, signal?: AbortSignal) {
    return this.client.json(
      `/api/v1/scheduling/vwork-templates?${new URLSearchParams({ entityId })}`,
      s.isVworkTemplates,
      signal,
    );
  }
  assignedSchedule(signal?: AbortSignal) {
    return this.client.json("/api/v1/scheduling/assigned", s.isEntries, signal);
  }
  preparationTasks(signal?: AbortSignal) {
    return this.client.json("/api/v1/scheduling/preparation-tasks", s.isTasks, signal);
  }
  async forecastGrid(
    entity: string,
    startMonth: string,
    signal?: AbortSignal,
  ): Promise<ForecastGrid> {
    if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(startMonth)) throw new ApiError(400, "INVALID_REQUEST");
    const grid = await this.client.json(
      `${root(entity)}/forecast/grid?startMonth=${startMonth}&monthCount=8`,
      isForecastGrid,
      signal,
    );
    if (grid.entityId !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return grid;
  }
  saveForecastGridAmount(
    entity: string,
    body: {
      month: string;
      direction: "IN" | "OUT";
      scope: "COMPANY" | "DOCUMENT" | "MANUAL";
      key: string;
      amount: string | null;
      reset?: boolean;
    },
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/grid/amount`,
      (value): value is { saved: boolean } => isRecord(value) && value.saved === true,
      signal,
      { method: "PUT", body },
    );
  }
  saveForecastGridHighlight(
    entity: string,
    body: { month: string; rowKey: string; colour: ForecastHighlightColour },
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/grid/highlight`,
      (value): value is { saved: boolean } => isRecord(value) && value.saved === true,
      signal,
      { method: "PUT", body },
    );
  }
  async greenLineSyncStatus(entity: string, signal?: AbortSignal): Promise<c.GreenLineSyncStatus> {
    const result = await this.client.json(
      `${root(entity)}/green-line/sync`,
      c.isGreenLineSyncStatus,
      signal,
    );
    if (result.entityId !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async workflowSync(entity: string, signal?: AbortSignal): Promise<c.WorkflowSyncStatus> {
    return this.workflowSyncRequest(entity, "GET", signal);
  }
  /** Starts the entity's sync, or joins the one already running; the server answers before it finishes. */
  async startWorkflowSync(entity: string, signal?: AbortSignal): Promise<c.WorkflowSyncStatus> {
    return this.workflowSyncRequest(entity, "POST", signal);
  }
  private async workflowSyncRequest(
    entity: string,
    verb: "GET" | "POST",
    signal: AbortSignal | undefined,
  ): Promise<c.WorkflowSyncStatus> {
    const result = await this.client.json(`${root(entity)}/sync`, c.isWorkflowSyncStatus, signal, {
      method: verb,
    });
    if (result.entityId !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async overview(
    entity: string | null,
    authorised: string[],
    period: { from: string; to: string },
    signal?: AbortSignal,
  ): Promise<Overview> {
    for (const value of authorised) id(value);
    if (entity !== null && !authorised.includes(entity)) throw new ApiError(400, "INVALID_REQUEST");
    const query = new URLSearchParams(entity === null ? {} : { entityId: id(entity) });
    query.set("from", period.from);
    query.set("to", period.to);
    const result = await this.client.json(
      `/api/v1/work-items/overview?${query}`,
      isOverview,
      signal,
    );
    const ids = new Set(authorised);
    if (
      result.openItems.some(
        ({ summary }) =>
          !ids.has(summary.entityId) || (entity !== null && summary.entityId !== entity),
      ) ||
      [...result.uninvoiced, ...result.unsent].some(
        (job) => !ids.has(job.entityId) || (entity !== null && job.entityId !== entity),
      )
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async myWork(
    entity: string | null,
    authorised: string[],
    signal?: AbortSignal,
  ): Promise<w.MyWork> {
    for (const value of authorised) id(value);
    if (entity !== null && !authorised.includes(entity)) throw new ApiError(400, "INVALID_REQUEST");
    const query = entity === null ? "" : `?entityId=${id(entity)}`;
    const result = await this.client.json(`/api/v1/work-items/my-work${query}`, w.isMyWork, signal);
    const ids = new Set(authorised);
    if (
      [
        ...result.needsAction,
        ...result.waiting,
        ...result.needsAttention,
        ...result.vworkJobs,
      ].some((row) => !ids.has(row.entityId) || (entity !== null && row.entityId !== entity))
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async workItems(
    entity: string,
    query: w.WorkItemQuery,
    signal?: AbortSignal,
  ): Promise<w.WorkItemPage> {
    id(entity);
    const params = new URLSearchParams();
    for (const [key, value] of Object.entries(query))
      if (key !== "entityId" && value !== undefined && value !== "") params.set(key, String(value));
    params.set("entityId", entity);
    const page = await this.client.json(`/api/v1/work-items?${params}`, w.isWorkItemPage, signal);
    if (
      page.page !== (query.page ?? 1) ||
      page.pageSize !== (query.pageSize ?? 25) ||
      page.items.some((item) => item.entityId !== entity)
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return page;
  }
  async workItem(entity: string, item: string, signal?: AbortSignal): Promise<w.WorkItemDetail> {
    const result = await this.client.json(
      `${root(entity)}/work-items/${id(item)}`,
      w.isWorkItemDetail,
      signal,
    );
    if (result.summary.entityId !== entity || result.summary.id !== item)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async setQuoteArchived(
    entity: string,
    item: string,
    version: number,
    archived: boolean,
    signal?: AbortSignal,
  ): Promise<w.WorkItemDetail> {
    const action = archived ? "archive" : "restore";
    const result = await this.client.json(
      `${root(entity)}/work-items/${id(item)}/${action}`,
      w.isWorkItemDetail,
      signal,
      { method: "POST", body: { version } },
    );
    if (result.summary.entityId !== entity || result.summary.id !== item)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async createJobDraft(
    entity: string,
    item: string,
    signal?: AbortSignal,
  ): Promise<w.CreateJobDraft> {
    const result = await this.client.json(
      `${root(entity)}/work-items/${id(item)}/job-draft`,
      w.isCreateJobDraft,
      signal,
    );
    if (result.entityId !== entity || result.itemId !== item)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async listJobTemplates(
    entity: string,
    item: string,
    signal?: AbortSignal,
  ): Promise<components["schemas"]["VworkJobTemplates"]> {
    return this.client.json(
      `${root(entity)}/work-items/${id(item)}/vwork-templates`,
      (value): value is components["schemas"]["VworkJobTemplates"] =>
        isRecord(value) &&
        Array.isArray(value.templates) &&
        value.templates.every(
          (template: unknown) =>
            isRecord(template) &&
            typeof template.id === "string" &&
            /^[0-9]{1,32}$/.test(template.id) &&
            typeof template.name === "string" &&
            template.name.length > 0,
        ),
      signal,
    );
  }
  async createVworkJob(
    entity: string,
    item: string,
    body: w.CreateJobRequest,
    signal?: AbortSignal,
  ): Promise<w.CreateJobResult> {
    return this.client.json(
      `${root(entity)}/work-items/${id(item)}/vwork-job`,
      w.isCreateJobResult,
      signal,
      { method: "POST", body },
    );
  }
  async lookupVworkOperation(
    entity: string,
    item: string,
    operation: string,
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/work-items/${id(item)}/operations/${id(operation)}/lookup`,
      w.isLookupResult,
      signal,
      { method: "POST" },
    );
  }
  async retryVworkOperation(
    entity: string,
    item: string,
    operation: string,
    body: w.CreateJobRequest,
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/work-items/${id(item)}/operations/${id(operation)}/retry`,
      w.isCreateJobResult,
      signal,
      { method: "POST", body },
    );
  }
  async updateWorkItem(
    entity: string,
    item: string,
    body: {
      version: number;
      notes?: string;
      followUpDate?: string;
      clearFollowUp?: boolean;
      ownerId?: string;
      clearOwner?: boolean;
    },
    signal?: AbortSignal,
  ) {
    const result = await this.client.json(
      `${root(entity)}/work-items/${id(item)}`,
      w.isWorkItemDetail,
      signal,
      { method: "PATCH", body },
    );
    if (result.summary.entityId !== entity || result.summary.id !== item)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async markQuoteAccepted(entity: string, item: string, version: number, signal?: AbortSignal) {
    const result = await this.client.json(
      `${root(entity)}/work-items/${id(item)}/mark-accepted`,
      w.isWorkItemDetail,
      signal,
      { method: "POST", body: { version } },
    );
    if (result.summary.entityId !== entity || result.summary.id !== item)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async vworkJobs(
    entity: string,
    query: v.VworkJobQuery,
    signal?: AbortSignal,
  ): Promise<v.VworkJobPage> {
    id(entity);
    const params = new URLSearchParams();
    for (const [key, value] of Object.entries(query))
      if (value !== undefined && value !== "") params.set(key, String(value));
    const page = await this.client.json(
      `${root(entity)}/vwork-jobs?${params}`,
      v.isVworkJobPage,
      signal,
    );
    if (
      page.page !== (query.page ?? 1) ||
      page.pageSize !== (query.pageSize ?? 25) ||
      page.items.some((job) => job.entityId !== entity)
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return page;
  }
  async vworkJob(entity: string, job: string, signal?: AbortSignal): Promise<v.VworkJobDetail> {
    return this.vworkJobDetail(entity, job, `${root(entity)}/vwork-jobs/${jobKey(job)}`, signal);
  }
  private async vworkJobDetail(
    entity: string,
    job: string,
    path: string,
    signal?: AbortSignal,
    init?: { method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE"; body?: unknown },
  ): Promise<v.VworkJobDetail> {
    const result = await this.client.json(path, v.isVworkJobDetail, signal, init);
    if (result.job.entityId !== entity || result.job.id !== job)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async markVworkJobsInvoiced(entity: string, jobIds: string[], signal?: AbortSignal) {
    const result = await this.client.json(
      `${root(entity)}/vwork-jobs/mark-invoiced`,
      v.isMarkSummary,
      signal,
      { method: "POST", body: { jobIds } },
    );
    if (result.results.some((row) => !jobIds.includes(row.jobId)))
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async reviewVworkJobInvoice(
    entity: string,
    job: string,
    billing: v.Billing | undefined,
    signal?: AbortSignal,
  ) {
    const result = await this.client.json(
      `${root(entity)}/vwork-jobs/${jobKey(job)}/invoice-review`,
      v.isInvoiceReview,
      signal,
      { method: "POST", body: billing ? { billing } : {} },
    );
    if (result.jobId !== job) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async createVworkJobInvoice(
    entity: string,
    job: string,
    body: { version: number; fingerprint: string; billing?: v.Billing },
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/vwork-jobs/${jobKey(job)}/invoice`,
      v.isInvoiceResult,
      signal,
      { method: "POST", body },
    );
  }
  async searchXeroContacts(entity: string, job: string, search: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/vwork-jobs/${jobKey(job)}/xero-contacts?search=${encodeURIComponent(search)}`,
      v.isContactOptions,
      signal,
    );
  }
  async linkVworkJobQuote(
    entity: string,
    job: string,
    body: { version: number; workItemId: string },
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/quote-link`,
      signal,
      { method: "POST", body: { version: body.version, workItemId: id(body.workItemId) } },
    );
  }
  async linkVworkJobInvoice(
    entity: string,
    job: string,
    body: { version: number; invoiceId: string },
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/invoice-link`,
      signal,
      { method: "POST", body: { version: body.version, invoiceId: id(body.invoiceId) } },
    );
  }
  async unlinkVworkJobInvoice(
    entity: string,
    job: string,
    body: { version: number; reason: string },
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/invoice-unlink`,
      signal,
      { method: "POST", body },
    );
  }
  async closeVworkJobNoInvoice(
    entity: string,
    job: string,
    body: { version: number; reason: string },
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/no-invoice-needed`,
      signal,
      { method: "POST", body },
    );
  }
  async reopenVworkJobInvoicing(
    entity: string,
    job: string,
    version: number,
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/reopen-invoicing`,
      signal,
      { method: "POST", body: { version } },
    );
  }
  async assignVworkJob(
    entity: string,
    job: string,
    body: { version: number; ownerId?: string },
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/assignment`,
      signal,
      { method: "PATCH", body },
    );
  }
  async requestVworkJobSheet(
    entity: string,
    job: string,
    invoiceId: string,
    action: "CREATE" | "RECREATE",
    signal?: AbortSignal,
  ) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/job-sheet`,
      signal,
      { method: "POST", body: { invoiceId, action } },
    );
  }
  async retryVworkJobSheet(entity: string, job: string, signal?: AbortSignal) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/job-sheet/retry`,
      signal,
      { method: "POST" },
    );
  }
  async retryVworkJobNote(entity: string, job: string, note: string, signal?: AbortSignal) {
    return this.vworkJobDetail(
      entity,
      job,
      `${root(entity)}/vwork-jobs/${jobKey(job)}/notes/${id(note)}/retry`,
      signal,
      { method: "POST" },
    );
  }
  async closeWorkItem(
    entity: string,
    item: string,
    kind: "close-lost",
    body: { version: number; reason: string },
    signal?: AbortSignal,
  ) {
    const result = await this.client.json(
      `${root(entity)}/work-items/${id(item)}/${kind}`,
      w.isWorkItemDetail,
      signal,
      { method: "POST", body },
    );
    if (result.summary.entityId !== entity || result.summary.id !== item)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  /** `financialYear` is the calendar year the financial year starts in; null asks for the server's current year. */
  async forecast(entity: string, financialYear: number | null, signal?: AbortSignal) {
    const query = financialYear === null ? "" : `?financialYearStart=${financialYear}`;
    const result = await this.client.json(`${root(entity)}/forecast${query}`, f.isForecast, signal);
    if (
      result.entityId !== entity ||
      (financialYear !== null && yearOf(result.financialYearStart) !== financialYear) ||
      !matchesPeriod(result.months, result.financialYearStart)
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async forecastItems(entity: string, month: string, signal?: AbortSignal) {
    const result = await this.client.json(
      `${root(entity)}/forecast/months/${encodeURIComponent(month)}/items`,
      f.isMonthItems,
      signal,
    );
    if (result.month !== month || result.items.some((item) => item.bucket !== month))
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async saveForecastCompanyNote(entity: string, company: string, note: string) {
    const result = await this.client.json(
      `${root(entity)}/forecast/company-note`,
      (value): value is { company: string; note: string | null } =>
        isRecord(value) &&
        typeof value.company === "string" &&
        (value.note === null || typeof value.note === "string"),
      undefined,
      { method: "PUT", body: { company, note } },
    );
    if (result.company !== company) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  /** Saves the internal note for one forecast transaction; a blank note removes it. Notes stay in this application. */
  async saveForecastTransactionNote(
    entity: string,
    source: string,
    sourceId: string,
    note: string,
    signal?: AbortSignal,
  ) {
    const result = await this.client.json(
      `${root(entity)}/forecast/transactions/${encodeURIComponent(source)}/${id(sourceId)}/note`,
      f.isTransactionNote,
      signal,
      { method: "PUT", body: { note } },
    );
    if (result.sourceId !== sourceId || result.source !== source)
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  /** Freezes a month's planned lines. The server appends only lines not already in a forecast. */
  async generateForecastMonth(entity: string, month: string, signal?: AbortSignal) {
    const result = await this.client.json(
      `${root(entity)}/forecast/months/${encodeURIComponent(month)}/generate`,
      f.isGeneration,
      signal,
      { method: "POST" },
    );
    if (result.month !== month) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async forecastDocument(entity: string, documentId: string, signal?: AbortSignal) {
    const result = await this.client.json(
      `${root(entity)}/forecast/documents/${id(documentId)}`,
      f.isDocument,
      signal,
    );
    if (result.id !== documentId) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  forecastDocuments(
    entity: string,
    page: number,
    type: string,
    includeSettled: boolean,
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/documents?page=${page}&pageSize=25&type=${type}&includeSettled=${includeSettled}`,
      f.isDocumentPage,
      signal,
    );
  }
  forecastAdjustment(
    entity: string,
    documentId: string,
    body: { expectedDateOverride?: string | null; excluded?: boolean; exclusionReason?: string },
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/documents/${id(documentId)}/adjustment`,
      f.isAdjustment,
      signal,
      { method: "PUT", body },
    );
  }
  forecastSplits(
    entity: string,
    documentId: string,
    lines: { expectedDate: string; amount: string }[],
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/documents/${id(documentId)}/splits`,
      f.isAdjustment,
      signal,
      { method: "PUT", body: { lines } },
    );
  }
  forecastConflict(
    entity: string,
    documentId: string,
    resolution: "KEEP_SCHEDULE" | "DISCARD_SCHEDULE",
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/documents/${id(documentId)}/conflict`,
      f.isAdjustment,
      signal,
      { method: "POST", body: { resolution } },
    );
  }
  saveForecastOpening(
    entity: string,
    month: string,
    openingBalance: string,
    source: string,
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/periods/${encodeURIComponent(month)}/opening-balance`,
      (v): v is { openingBalance: string; source?: string } => isOpening(v),
      signal,
      { method: "PUT", body: { openingBalance, source } },
    );
  }
  forecastManualItems(entity: string, inactive: boolean, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/forecast/manual-items?includeInactive=${inactive}`,
      f.isManualList,
      signal,
    );
  }
  saveForecastManual(entity: string, item: f.ManualInput, itemId?: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/forecast/manual-items${itemId ? `/${id(itemId)}` : ""}`,
      f.isManual,
      signal,
      { method: itemId ? "PATCH" : "POST", body: item },
    );
  }
  createGridManual(
    entity: string,
    item: f.ManualInput,
    positionBefore: string | null,
    signal?: AbortSignal,
  ) {
    return this.client.json(`${root(entity)}/forecast/manual-items/grid`, f.isManual, signal, {
      method: "POST",
      body: { item, positionBefore },
    });
  }
  deactivateForecastManual(entity: string, itemId: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/forecast/manual-items/${id(itemId)}/deactivate`,
      f.isManual,
      signal,
      { method: "POST" },
    );
  }
  forecastStaffing(entity: string, inactive: boolean, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/forecast/staffing?includeInactive=${inactive}`,
      f.isStaffList,
      signal,
    );
  }
  saveForecastStaffing(
    entity: string,
    item: f.StaffingInput,
    itemId?: string,
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${root(entity)}/forecast/staffing${itemId ? `/${id(itemId)}` : ""}`,
      f.isStaff,
      signal,
      { method: itemId ? "PATCH" : "POST", body: item },
    );
  }
  deactivateForecastStaffing(entity: string, itemId: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/forecast/staffing/${id(itemId)}/deactivate`,
      f.isStaff,
      signal,
      { method: "POST" },
    );
  }
  forecastSyncHistory(entity: string, signal?: AbortSignal) {
    return this.client.json(`${root(entity)}/forecast/sync`, f.isSyncList, signal);
  }
  forecastAudit(entity: string, page: number, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/forecast/audit?page=${page}&pageSize=25`,
      f.isAudit,
      signal,
    );
  }
  exportForecastGrid(entity: string, startMonth: string, signal?: AbortSignal) {
    if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(startMonth)) throw new ApiError(400, "INVALID_REQUEST");
    return this.client.forecastExport(
      `${root(entity)}/forecast/grid-export?startMonth=${startMonth}`,
      signal,
    );
  }
  async combinedForecast(entities: string[], financialYear: number | null, signal?: AbortSignal) {
    const year = financialYear === null ? "" : `&financialYearStart=${financialYear}`;
    const result = await this.client.json(
      `/api/v1/forecast/combined?entityIds=${entities.map(id).join(",")}${year}`,
      f.isCombined,
      signal,
    );
    if (
      (financialYear !== null && yearOf(result.financialYearStart) !== financialYear) ||
      !matchesPeriod(result.months, result.financialYearStart) ||
      result.entities.length !== entities.length ||
      new Set(result.entities.map((e) => e.entityId)).size !== entities.length ||
      result.entities.some(
        (e) =>
          !e.entityId ||
          !entities.includes(e.entityId) ||
          !matchesPeriod(e.months, result.financialYearStart),
      )
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  me(signal?: AbortSignal) {
    return this.client.json("/api/v1/me", c.isProfile, signal);
  }
  entities(signal?: AbortSignal) {
    return this.client.json("/api/v1/entities", c.isEntities, signal);
  }
  createEntity(displayName: string, signal?: AbortSignal) {
    return this.client.json("/api/v1/entities", c.isEntity, signal, {
      method: "POST",
      body: { displayName },
    });
  }
  async renameEntity(entity: string, displayName: string, signal?: AbortSignal): Promise<c.Entity> {
    const result = await this.client.json(root(entity), c.isEntity, signal, {
      method: "PATCH",
      body: { displayName },
    });
    if (result.id !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async setEntityCalendarColour(
    entity: string,
    colour: string | null,
    signal?: AbortSignal,
  ): Promise<c.Entity> {
    const result = await this.client.json(`${root(entity)}/calendar-colour`, c.isEntity, signal, {
      method: "PUT",
      body: { colour },
    });
    if (result.id !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  archiveEntity(entity: string, signal?: AbortSignal) {
    return this.client.noContent(`${root(entity)}/archive`, signal, { method: "POST" });
  }
  async invoices(
    entity: string,
    query: c.InvoiceQuery,
    signal?: AbortSignal,
  ): Promise<c.InvoicePage> {
    const params = new URLSearchParams();
    for (const [key, value] of Object.entries(query))
      if (value !== undefined && value !== "") params.set(key, String(value));
    const page = await this.client.json(`${root(entity)}/invoices?${params}`, c.isPage, signal);
    if (
      page.page !== (query.page ?? 1) ||
      page.pageSize !== (query.pageSize ?? 25) ||
      page.items.some((row) => row.type !== (query.type ?? "ACCREC"))
    )
      throw new ApiError(502, "INVALID_RESPONSE");
    return page;
  }
  async invoice(
    entity: string,
    type: c.InvoiceType,
    invoice: string,
    signal?: AbortSignal,
  ): Promise<c.InvoiceDetail> {
    const detail = await this.client.json(
      `${document(entity, invoice)}?type=${type}`,
      c.isDetail,
      signal,
    );
    if (detail.invoice.id !== invoice || detail.invoice.type !== type)
      throw new ApiError(502, "INVALID_RESPONSE");
    return detail;
  }
  attachments(entity: string, type: c.InvoiceType, invoice: string, signal?: AbortSignal) {
    return this.client.json(
      `${document(entity, invoice)}/attachments?type=${type}`,
      c.arrayOf(c.isAttachment),
      signal,
    );
  }
  file(
    entity: string,
    type: c.InvoiceType,
    invoice: string,
    attachment: string,
    preview: boolean,
    signal?: AbortSignal,
  ) {
    return this.client.download(
      `${document(entity, invoice)}/attachments/${id(attachment)}/file?type=${type}&preview=${preview}`,
      signal,
    );
  }
  async assign(
    entity: string,
    invoice: string,
    assigneeId: string | null,
    signal?: AbortSignal,
  ): Promise<c.Assignment> {
    if (assigneeId !== null) id(assigneeId);
    const result = await this.client.json(
      `${document(entity, invoice)}/assignment?type=ACCREC`,
      c.isAssignment,
      signal,
      { method: "PUT", body: { assigneeId } },
    );
    if (result.invoiceId !== invoice) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async connection(entity: string, signal?: AbortSignal): Promise<c.Connection> {
    const result = await this.client.json(`${root(entity)}/xero`, c.isConnection, signal);
    if (result.entityId !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  startConnection(entity: string, signal?: AbortSignal) {
    return this.client.json(`${root(entity)}/xero/authorization`, c.isAuthorization, signal, {
      method: "POST",
    });
  }
  async attempt(attempt: string, signal?: AbortSignal): Promise<c.Attempt> {
    const result = await this.client.json(
      `/api/v1/xero/attempts/${id(attempt)}`,
      c.isAttempt,
      signal,
    );
    if (result.id !== attempt) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  confirmConnection(attempt: string, connectionId: string, signal?: AbortSignal) {
    id(connectionId);
    return this.client.json(
      `/api/v1/xero/attempts/${id(attempt)}/connection`,
      c.isConnection,
      signal,
      { method: "PUT", body: { connectionId } },
    );
  }
  staff(signal?: AbortSignal) {
    return this.client.json("/api/v1/staff", c.arrayOf(c.isStaffOption), signal);
  }
  vworkConnection(signal?: AbortSignal) {
    return this.client.json("/api/v1/vwork-connection", c.isVworkConnection, signal);
  }
  entityVworkTemplates(entity: string, signal?: AbortSignal) {
    return this.client.json(`${root(entity)}/vwork-templates`, c.isEntityVworkTemplates, signal);
  }
  saveEntityVworkTemplates(
    entity: string,
    body: c.EntityVworkTemplatesRequest,
    signal?: AbortSignal,
  ) {
    return this.client.json(`${root(entity)}/vwork-templates`, c.isEntityVworkTemplates, signal, {
      method: "PUT",
      body,
    });
  }
  dispatchTemplates(entity: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/vwork-catalogue`,
      (value): value is { id: string; name: string }[] =>
        Array.isArray(value) &&
        value.every((t) => isRecord(t) && typeof t.id === "string" && typeof t.name === "string"),
      signal,
    );
  }
  dispatchWorkers(entity: string, signal?: AbortSignal) {
    return this.client.json(`${root(entity)}/vwork-workers`, isDispatchWorkers, signal);
  }
  availableVworkWorkers(entity: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/vwork-workers/available`,
      (value): value is { id: string; name: string }[] =>
        Array.isArray(value) &&
        value.every((w) => isRecord(w) && typeof w.id === "string" && typeof w.name === "string"),
      signal,
    );
  }
  saveDispatchWorker(
    entity: string,
    employeeId: string,
    workerId: string | null,
    signal?: AbortSignal,
  ) {
    return this.client.json(`${root(entity)}/vwork-workers`, isDispatchWorkers, signal, {
      method: "PUT",
      body: { employeeId, workerId },
    });
  }
  vworkJobTypeTemplates(entity: string, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/vwork-job-type-templates`,
      c.isVworkJobTypeTemplates,
      signal,
    );
  }
  saveVworkJobTypeTemplates(entity: string, body: c.VworkJobTypeTemplates, signal?: AbortSignal) {
    return this.client.json(
      `${root(entity)}/vwork-job-type-templates`,
      c.isVworkJobTypeTemplates,
      signal,
      { method: "PUT", body },
    );
  }
  vworkGroups(signal?: AbortSignal) {
    return this.client.json("/api/v1/vwork/groups", c.isVworkGroups, signal);
  }
  entityVworkGroups(entity: string, signal?: AbortSignal) {
    return this.client.json(`${root(entity)}/vwork-groups`, c.isEntityVworkGroups, signal);
  }
  saveEntityVworkGroups(entity: string, body: c.EntityVworkGroupsRequest, signal?: AbortSignal) {
    return this.client.json(`${root(entity)}/vwork-groups`, c.isEntityVworkGroups, signal, {
      method: "PUT",
      body,
    });
  }
  connectVwork(apiKey: string, signal?: AbortSignal) {
    return this.client.json("/api/v1/vwork-connection", c.isVworkConnection, signal, {
      method: "PUT",
      body: { apiKey },
    });
  }
  disconnectVwork(signal?: AbortSignal) {
    return this.client.json("/api/v1/vwork-connection", c.isVworkConnection, signal, {
      method: "DELETE",
    });
  }
  async greenLineSettings(entity: string, signal?: AbortSignal): Promise<c.GreenLineSettings> {
    const result = await this.client.json(
      `${root(entity)}/green-line/settings`,
      c.isDirectorGreenLineSettings,
      signal,
    );
    if (result.entityId !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  async saveGreenLineSettings(
    entity: string,
    body: c.GreenLineSettingsRequest,
    signal?: AbortSignal,
  ): Promise<c.GreenLineSettings> {
    const result = await this.client.json(
      `${root(entity)}/green-line/settings`,
      c.isDirectorGreenLineSettings,
      signal,
      {
        method: "PUT",
        body,
      },
    );
    if (result.entityId !== entity) throw new ApiError(502, "INVALID_RESPONSE");
    return result;
  }
  users(signal?: AbortSignal) {
    return this.client.json("/api/v1/users", c.arrayOf(c.isStaff), signal);
  }
  permissions(signal?: AbortSignal) {
    return this.client.json("/api/v1/permissions", isPermissionMatrix, signal);
  }
  effectiveModules(signal?: AbortSignal) {
    return this.client.json("/api/v1/permissions/modules", isEffectiveModules, signal);
  }
  savePermissions(changes: PermissionChange[], signal?: AbortSignal) {
    return this.client.json("/api/v1/permissions", isPermissionMatrix, signal, {
      method: "PUT",
      body: { changes },
    });
  }
  createUser(body: c.CreateStaff, signal?: AbortSignal) {
    return this.client.json("/api/v1/users", c.isStaff, signal, { method: "POST", body });
  }
  updateUser(user: string, body: c.UpdateStaff, signal?: AbortSignal) {
    return this.client.json(`/api/v1/users/${id(user)}`, c.isStaff, signal, {
      method: "PATCH",
      body,
    });
  }
}
