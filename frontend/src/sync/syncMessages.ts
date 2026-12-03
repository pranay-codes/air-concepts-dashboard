import type { WorkflowSyncStatus } from "../api/contracts";

export type SyncStep = WorkflowSyncStatus["steps"][number]["step"];

export const stepLabels: Record<SyncStep, string> = {
  QUOTES: "Xero quotes",
  VWORK_JOBS: "vWork jobs",
  INVOICE_STATUS: "Xero invoice status",
  FORECAST: "Forecast invoices and bills",
};

/** Plain explanations of the stable codes a sync can record. */
const syncErrors: Record<string, string> = {
  SYNC_IN_PROGRESS: "A sync is already running for this entity.",
  SYNC_RATE_LIMITED: "Wait one minute before syncing this entity again.",
  SYNC_FAILED: "The sync could not be completed. Run it again or ask an administrator.",
  QUOTE_SYNC_COMPLETENESS_UNVERIFIED:
    "Some quotes may be missing. Ask an administrator to check the sync.",
  VWORK_NOT_CONNECTED: "Not connected. Ask a Director to check Settings.",
  QUOTE_SYNC_INVOICE_CHECK_REQUIRED:
    "A quote needs an invoice check before sync can finish. Ask an administrator to review it.",
  INVOICE_SYNC_PARTIAL:
    "Some invoices could not be checked. Retry the sync or ask an administrator to review it.",
  INVOICE_STATUS_PARTIAL: "Some invoices could not be checked in Xero. Run the sync again.",
  INVOICE_STATUS_REMAINING: "Not all invoices were checked. The rest are checked on the next sync.",
  INVOICE_STATUS_CHECK_FAILED: "Invoice statuses were not checked. Run the sync again.",
  INVOICE_LOOKUP_INCOMPLETE:
    "An invoice check could not be completed. Retry the sync or ask an administrator to review it.",
  QUOTE_SYNC_PAGE_LIMIT:
    "The quote sync reached its page limit before finishing. Ask an administrator to review the sync.",
  QUOTE_SYNC_INVALID_PAGE:
    "Xero returned inconsistent quote results. Retry the sync; if it continues, ask an administrator to review it.",
  XERO_NOT_CONNECTED:
    "This entity is not connected to Xero. Ask a Director to connect it in Settings.",
  XERO_RECONNECT_REQUIRED: "Xero access needs to be reconnected by a Director in Settings.",
  XERO_SCOPE_REQUIRED: "Xero permissions need attention from a Director in Settings.",
  XERO_ORGANISATION_ACCESS_DENIED:
    "Xero refused access to this entity. Ask a Director to check its connection.",
  XERO_RATE_LIMITED: "Xero has limited requests. Wait before syncing again.",
  XERO_DAILY_BUDGET_RESERVED:
    "Xero's daily request allowance is nearly used. Background updates are paused; try again later.",
  XERO_UNAVAILABLE: "Xero could not be reached. Try syncing again later.",
  XERO_PROVIDER_FAILED:
    "Xero could not complete the request. Retry or ask an administrator to check the connection.",
  XERO_INVALID_RESPONSE:
    "Xero returned incomplete or inconsistent data. Retry or ask an administrator to review it.",
  XERO_TENANT_CHANGED:
    "The Xero organisation changed. Ask a Director to review this entity's jobs and connection.",
  VWORK_NOT_CONFIGURED:
    "The vWork integration is not configured. Ask an administrator to check its setup.",
  VWORK_KEY_NOT_CONFIGURED: "The vWork credential setup needs attention from an administrator.",
  VWORK_CREDENTIAL_UNREADABLE:
    "The saved vWork credential could not be read. Ask an administrator to check the connection.",
  VWORK_RATE_LIMITED: "vWork has limited requests. Wait before syncing again.",
  VWORK_JOBS_PARTIAL: "Some vWork jobs could not be recorded. Run the sync again.",
  VWORK_SYNC_TOO_MANY_CHANGES:
    "Too many vWork job changes to read at once. Ask an administrator to review the vWork sync.",
  VWORK_SEARCH_UNVERIFIED:
    "The dashboard cannot yet verify vWork job searches. Ask an administrator to review the integration.",
  VWORK_LINK_UNVERIFIED:
    "A vWork job could not be safely linked. Ask an administrator to review the job.",
  VWORK_SYNC_OPERATION_IN_PROGRESS:
    "A job operation is still in progress. Resolve it before syncing again.",
  QUOTE_SYNC_OPERATION_IN_PROGRESS:
    "A job operation is still in progress. Resolve it before syncing again.",
  INVOICE_SYNC_OPERATION_IN_PROGRESS:
    "An invoice operation is still in progress. Resolve it before syncing again.",
  FORECAST_SYNC_IN_PROGRESS: "A forecast sync is already running for this entity.",
  FORECAST_SYNC_FAILED: "The forecast sync did not complete. Check Forecast History.",
  FORECAST_SYNC_TOO_MANY_CHANGES:
    "More than 200 settlement checks are needed. Ask an administrator to review and rerun the sync.",
  FORECAST_SYNC_CONNECTION_CHANGED: "The Xero connection changed during sync. Run it again.",
  FORECAST_TENANT_CHANGED:
    "The stored forecast belongs to a different Xero organisation. Ask an administrator to review it.",
  FORECAST_CURRENCY_UNSUPPORTED:
    "A document uses a currency the forecast cannot include. Ask an administrator to review it.",
};

const changedCodes = new Set([
  "QUOTE_SYNC_CONNECTION_CHANGED",
  "INVOICE_SYNC_CONNECTION_CHANGED",
  "VWORK_CONNECTION_CHANGED",
  "VWORK_SYNC_CHANGED",
  "INVOICE_SYNC_CHANGED",
  "WORK_ITEM_CHANGED",
  "XERO_CONNECTION_CHANGED",
  "SYNC_EXPIRED",
]);

export function syncErrorMessage(code: string | null | undefined): string {
  if (code && syncErrors[code]) return syncErrors[code];
  if (code && changedCodes.has(code))
    return "The connection or a record changed during sync. Sync again; if it continues, ask an administrator to review it.";
  return "The sync could not be completed. Try again or ask an administrator to review the sync details.";
}
