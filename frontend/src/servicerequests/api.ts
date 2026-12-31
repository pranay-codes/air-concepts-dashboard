import type { ApiClient } from "../api/client";
import type { QuoteLineDraft } from "../quotes/lines";
import * as c from "./contracts";

const base = "/api/v1/service-requests";
const query = (values: Record<string, string | null | undefined>) => {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(values)) if (value) params.set(key, value);
  const text = params.toString();
  return text ? `?${text}` : "";
};
const one = (id: string) => `${base}/${encodeURIComponent(id)}`;

/** Service request calls. Entity access and permissions are enforced by the server on every request. */
export class ServiceRequestApi {
  constructor(private readonly client: ApiClient) {}

  list(
    criteria: {
      entityId: string | null;
      filter: c.RequestFilter;
      status: c.RequestStatus | "";
      search: string;
      page: number;
      sort: c.RequestSort;
      direction: c.SortDirection;
    },
    signal?: AbortSignal,
  ) {
    return this.client.json(
      `${base}${query({ ...criteria, page: String(criteria.page) })}`,
      c.isPage,
      signal,
    );
  }
  get(id: string, signal?: AbortSignal) {
    return this.client.json(one(id), c.isDetail, signal);
  }
  save(id: string, body: c.RequestDraft) {
    return this.client.json(one(id), c.isDetail, undefined, { method: "PUT", body });
  }
  timeline(id: string, signal?: AbortSignal) {
    return this.client.json(`${one(id)}/timeline`, c.isTimeline, signal);
  }
  myWork(entityId: string | null, signal?: AbortSignal) {
    return this.client.json(`${base}/needs-me${query({ entityId })}`, c.isMyWork, signal);
  }
  choices(entityId: string, type: c.RecordType, search: string, signal?: AbortSignal) {
    return this.client.json(
      `${base}/choices${query({ entityId, type, search })}`,
      c.isRecordChoices,
      signal,
    );
  }
  duplicates(
    criteria: {
      entityId: string;
      siteAddress: string;
      contactId: string | null;
      excludeId: string | null;
    },
    signal?: AbortSignal,
  ) {
    return this.client.json(`${base}/duplicates${query(criteria)}`, c.isDuplicates, signal);
  }
  /** SR-ADDR-01: New Zealand addresses from the LINZ register. */
  addresses(search: string, signal?: AbortSignal) {
    return this.client.json(`${base}/addresses${query({ search })}`, c.isAddresses, signal);
  }
  recordLink(entityId: string, type: c.RecordType, recordId: string, signal?: AbortSignal) {
    return this.client.json(
      `${base}/record-link${query({ entityId, type, recordId })}`,
      c.isRecordLink,
      signal,
    );
  }
  settings(entityId: string, signal?: AbortSignal) {
    return this.client.json(`${base}/settings${query({ entityId })}`, c.isSettings, signal);
  }
  saveSettings(body: {
    entityId: string;
    overdueWorkingDays: number;
    xeroShortCode: string | null;
    quoteExpiryDays: number;
  }) {
    return this.client.json(`${base}/settings`, c.isSettings, undefined, { method: "PUT", body });
  }
  workload(entityId: string | null, signal?: AbortSignal) {
    return this.client.json(`${base}/workload${query({ entityId })}`, c.isWorkload, signal);
  }
  deletion(id: string, signal?: AbortSignal) {
    return this.client.json(`${one(id)}/deletion`, c.isDeletion, signal);
  }
  remove(id: string, version: number) {
    return this.client.noContent(`${one(id)}?version=${version}`, undefined, { method: "DELETE" });
  }
  assign(id: string, version: number, assigneeId: string) {
    return this.command(id, "assignee", { version, assigneeId });
  }
  link(id: string, version: number, type: c.RecordType, recordId: string) {
    return this.command(id, "links", { version, type, recordId });
  }
  unlink(id: string, version: number, type: c.RecordType, recordId: string) {
    return this.command(id, "unlink", { version, type, recordId });
  }
  close(
    id: string,
    body: {
      version: number;
      reason: c.CloseReason;
      note: string;
      confirmUnfinishedWork: boolean;
    },
  ) {
    return this.command(id, "close", body);
  }
  reopen(id: string, version: number) {
    return this.command(id, "reopen", { version });
  }
  createContact(id: string, version: number, confirmNew: boolean) {
    return this.client.json(`${one(id)}/xero-contact`, c.isContactResult, undefined, {
      method: "POST",
      body: { version, confirmNew },
      timeoutMs: 45_000,
    });
  }
  saveQuotePreparation(
    id: string,
    entryId: string,
    body: { version: number; lines: QuoteLineDraft[] },
  ) {
    return this.client.json(
      `${one(id)}/quote-preparations/${encodeURIComponent(entryId)}`,
      c.isPreparation,
      undefined,
      { method: "PUT", body },
    );
  }
  createDraftQuote(id: string, body: c.DraftQuoteCreate) {
    return this.client.json(`${one(id)}/draft-quote`, c.isDetail, undefined, {
      method: "POST",
      body,
    });
  }
  /** DEF-095: after creating a request, link the matching Xero contact or create it. Xero problems come back as UNAVAILABLE. */
  resolveContact(id: string, billingAddress?: string) {
    return this.client.json(`${one(id)}/xero-contact/resolve`, c.isContactResult, undefined, {
      method: "POST",
      ...(billingAddress ? { body: { billingAddress } } : {}),
      timeoutMs: 45_000,
    });
  }
  private command(id: string, name: string, body: unknown) {
    return this.client.json(`${one(id)}/${name}`, c.isDetail, undefined, { method: "POST", body });
  }
}
