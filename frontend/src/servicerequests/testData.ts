import { vi } from "vitest";
import type { DashboardApi } from "../api/dashboard";
import type { RequestDetail, RequestSettings, RequestSummary } from "./contracts";

export const entityA = { id: "a", displayName: "Services" };
export const entityB = { id: "b", displayName: "Commercial" };
export const director = { subject: "me", role: "DIRECTOR" as const, displayName: "Me" };
export const standard = { subject: "sam", role: "STANDARD_USER" as const, displayName: "Sam" };
export const jay = { id: "jay", name: "Jay Example", active: true };
export const sam = { id: "sam-staff", name: "Sam Sample", active: true };

export const summary: RequestSummary = {
  id: "r1",
  entityId: "a",
  entityName: "Services",
  reference: "SR-0001",
  customerName: "Kiwi Cafe",
  siteAddress: "1 Queen Street",
  issueDescription: "Heat pump not cooling",
  status: "NEW",
  nextAction: "ARRANGE_ASSESSMENT",
  owner: jay,
  actionOwner: jay,
  flags: [],
  otherQuotes: 0,
  otherJobs: 0,
  statusEnteredAt: "2026-12-09T00:00:00Z",
  daysInStatus: 2,
  createdAt: "2026-12-09T00:00:00Z",
  version: 3,
};

export const detail: RequestDetail = {
  summary,
  contactDetails: "Jo, 021 000 000",
  contactFields: { name: "", email: "", phone: "", mobile: "" },
  notes: "Side door",
  source: "PHONE",
  equipmentNote: "Rooftop unit",
  preferredDate: "2026-12-15",
  contact: null,
  closeReason: null,
  closingNote: null,
  closedAt: null,
  appointments: [],
  quotes: [],
  jobs: [],
  customerHistory: [],
  capabilities: {
    edit: true,
    link: true,
    unlink: true,
    close: true,
    reopen: false,
    createContact: false,
    delete: true,
  },
};

export const settings: RequestSettings = {
  entityId: "a",
  overdueWorkingDays: 3,
  xeroShortCode: null,
  canCreate: true,
  canManage: true,
  staff: [jay, sam],
  serviceManagerId: "jay",
  quoteExpiryDays: 14,
};

/** A synthetic API holding only the calls the service request screens make. */
export function fakeApi(overrides: Record<string, unknown> = {}) {
  const serviceRequests = {
    list: vi.fn().mockResolvedValue({
      items: [summary],
      page: 1,
      more: false,
      counts: { open: 1, needsMe: 1, unassigned: 0, overdue: 0 },
    }),
    get: vi.fn().mockResolvedValue(detail),
    save: vi.fn().mockResolvedValue(detail),
    timeline: vi.fn().mockResolvedValue({ items: [], truncated: false }),
    myWork: vi.fn().mockResolvedValue({ items: [summary], links: [], truncated: false }),
    choices: vi.fn().mockResolvedValue({
      items: [{ id: "q1", label: "QU-0023", customerName: "Kiwi Cafe", detail: "Sent" }],
      more: false,
    }),
    duplicates: vi.fn().mockResolvedValue([]),
    addresses: vi.fn().mockResolvedValue([]),
    recordLink: vi.fn(),
    settings: vi.fn().mockResolvedValue(settings),
    saveSettings: vi.fn().mockResolvedValue(settings),
    workload: vi.fn(),
    assign: vi.fn().mockResolvedValue(detail),
    link: vi.fn().mockResolvedValue(detail),
    unlink: vi.fn().mockResolvedValue(detail),
    close: vi.fn().mockResolvedValue(detail),
    reopen: vi.fn().mockResolvedValue(detail),
    createContact: vi.fn(),
    createDraftQuote: vi.fn().mockResolvedValue(detail),
    resolveContact: vi
      .fn()
      .mockResolvedValue({ outcome: "LINKED_EXISTING", matches: [], contactId: "contact-1" }),
    deletion: vi
      .fn()
      .mockResolvedValue({ reference: "SR-0001", version: 3, deletable: true, blockers: [] }),
    remove: vi.fn().mockResolvedValue(undefined),
    ...overrides,
  };
  const api = {
    serviceRequests,
    workItem: vi.fn().mockResolvedValue({ allowedActions: ["CREATE_JOB"] }),
    listJobTemplates: vi.fn().mockResolvedValue({ templates: [{ id: "t1", name: "Service" }] }),
    searchScheduleContacts: vi.fn().mockResolvedValue([]),
    resolveScheduleContact: vi.fn().mockResolvedValue({}),
  };
  return { api: api as unknown as DashboardApi, raw: api, serviceRequests };
}
