import { useCallback } from "react";
import { ApiError, apiMessage, isAccessFailure } from "../api/client";
import type { Entity, GreenLineSyncStatus, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Notice } from "../ui/Feedback";
import { formatFetchTime } from "../ui/format";
import { PageHeader, type PageHeaderProps } from "../ui/PageHeader";
import { syncView } from "./myWorkModel";
import { useRefresh } from "./useRefresh";

type SystemStatus = GreenLineSyncStatus["xero"];

/**
 * The page header of a work screen together with the selected entity's Xero and vWork freshness:
 * "data as at" lines and "Sync now" in the header, warnings and technical details below it (UI-ALIGN-02).
 * The page's own Refresh button, when named, runs the same sync before reloading (GL-STATUS-09).
 */
export function SyncFreshness({
  api,
  entity,
  profile,
  header,
  onChanged,
  onAccessDenied,
  refreshLabel,
  reloading = false,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  header: PageHeaderProps;
  onChanged(): void;
  onAccessDenied(): void;
  refreshLabel?: string | undefined;
  reloading?: boolean;
}) {
  const key = `${profile.subject}:${profile.role}:${entity.id}`;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.greenLineSyncStatus(entity.id, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, onAccessDenied],
  );
  const status = useResource(`sync:${key}`, load);
  const action = useAction(`sync:${key}`);
  const pull = useRefresh(api, key, [entity], () => {
    status.refresh();
    onChanged();
  });
  const syncing = action.busy || pull.busy;
  async function refresh() {
    pull.clear();
    const result = await action.run(
      (signal) => api.refreshGreenLine(entity.id, signal),
      (error) => {
        status.refresh();
        onChanged();
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    if (result) {
      status.refresh();
      onChanged();
    }
  }
  const systems: { name: string; system: SystemStatus }[] = status.data
    ? [
        { name: "Xero", system: status.data.xero },
        { name: "vWork", system: status.data.vwork },
      ]
    : [];
  return (
    <>
      <PageHeader
        {...header}
        meta={
          <>
            <section aria-label={`${entity.displayName} data sync`} className="page-sync">
              {status.status === "loading" ? (
                <p role="status" className="page-sync-line">
                  Loading sync status…
                </p>
              ) : null}
              {systems.map(({ name, system }) => (
                <SystemLine key={name} name={name} system={system} />
              ))}
            </section>
            {header.meta}
          </>
        }
        actions={
          <>
            <button type="button" onClick={refresh} disabled={syncing}>
              {action.busy ? "Syncing…" : "Sync now"}
            </button>
            {refreshLabel ? (
              <button type="button" onClick={pull.run} disabled={syncing || reloading}>
                {pull.busy ? "Refreshing…" : refreshLabel}
              </button>
            ) : null}
            {header.actions}
          </>
        }
      />
      {status.status === "error" ? (
        <div className="notice warning page-alert">
          <p>Sync status is unavailable. Try again.</p>
          <button type="button" onClick={status.refresh}>
            Retry sync status
          </button>
        </div>
      ) : null}
      {systems
        .filter(({ system }) => system.latest?.status === "FAILED")
        .map(({ name, system }) => (
          <div className="page-alert" key={name}>
            <Notice tone="warning">
              <p>The latest {name} sync did not complete. Showing the last recorded data.</p>
              <p>{syncErrorMessage(system.latest?.errorCode)}</p>
            </Notice>
          </div>
        ))}
      {pull.message ? (
        <div className="page-alert">
          <Notice tone="warning">
            <p>{pull.message} Showing the latest recorded data.</p>
          </Notice>
        </div>
      ) : null}
      {action.error ? (
        <p role="alert" className="notice error page-alert">
          {action.error instanceof ApiError && action.error.status === 403
            ? "Only a Director, Financial Admin or the designated Service Manager can refresh."
            : apiMessage(action.error)}
        </p>
      ) : null}
      {status.data ? (
        <details className="sync-details">
          <summary>Sync details</summary>
          {systems.map(({ name, system }) => (
            <TechnicalDetails key={name} name={name} system={system} />
          ))}
        </details>
      ) : null}
    </>
  );
}

const syncErrors: Record<string, string> = {
  QUOTE_SYNC_COMPLETENESS_UNVERIFIED:
    "Some quotes may be missing. Ask an administrator to check the sync.",
  VWORK_NOT_CONNECTED: "Not connected. Ask a Director to check Settings.",
  QUOTE_SYNC_INVOICE_CHECK_REQUIRED:
    "A quote needs an invoice check before sync can finish. Ask an administrator to review it.",
  INVOICE_SYNC_PARTIAL:
    "Some invoices could not be checked. Retry the sync or ask an administrator to review it.",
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
  XERO_RATE_LIMITED: "Xero has limited requests. Wait before refreshing again.",
  XERO_UNAVAILABLE: "Xero could not be reached. Try refreshing again later.",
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
  VWORK_SEARCH_UNVERIFIED:
    "The dashboard cannot yet verify vWork job searches. Ask an administrator to review the integration.",
  VWORK_LINK_UNVERIFIED:
    "A vWork job could not be safely linked. Ask an administrator to review the job.",
  VWORK_SYNC_OPERATION_IN_PROGRESS:
    "A job operation is still in progress. Resolve it before refreshing again.",
  QUOTE_SYNC_OPERATION_IN_PROGRESS:
    "A job operation is still in progress. Resolve it before refreshing again.",
  INVOICE_SYNC_OPERATION_IN_PROGRESS:
    "An invoice operation is still in progress. Resolve it before refreshing again.",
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

function syncErrorMessage(code: string | null | undefined): string {
  if (code && syncErrors[code]) return syncErrors[code];
  if (code && changedCodes.has(code))
    return "The connection or a record changed during sync. Refresh again; if it continues, ask an administrator to review it.";
  return "The refresh could not be completed. Try again or ask an administrator to review the sync details.";
}

/** One system's freshness. A badge appears only when there is something to notice. */
function SystemLine({ name, system }: { name: string; system: SystemStatus }) {
  const view = syncView(system);
  return (
    <div role="group" aria-label={`${name} data`} className="page-sync-line">
      {view.lastSynced ? (
        <span>
          {name} data as at{" "}
          <time dateTime={view.lastSynced}>{formatFetchTime(view.lastSynced)}</time>
        </span>
      ) : (
        <span>{name} sync time unknown</span>
      )}
      {view.label === "Synced" ? null : <span className={`badge ${view.tone}`}>{view.label}</span>}
    </div>
  );
}

function TechnicalDetails({ name, system }: { name: string; system: SystemStatus }) {
  const latest = system.latest;
  return (
    <div>
      <h3>{name}</h3>
      <ul>
        {latest ? (
          <li>
            Latest refresh: {latest.status.toLowerCase()}, started{" "}
            {formatFetchTime(latest.startedAt)}
            {latest.errorCode ? `. Error code ${latest.errorCode}` : ""}
          </li>
        ) : (
          <li>No refresh has been recorded.</li>
        )}
        {system.lastFailure?.finishedAt ? (
          <li>Last failed refresh finished {formatFetchTime(system.lastFailure.finishedAt)}</li>
        ) : null}
      </ul>
    </div>
  );
}
