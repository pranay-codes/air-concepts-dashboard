import { Button } from "../ui/Action";
import { useCallback, type ReactNode } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, GreenLineSyncStatus, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { syncErrorMessage } from "../sync/syncMessages";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Notice } from "../ui/Feedback";
import { formatFetchTime } from "../ui/format";
import { PageHeader, type PageHeaderProps } from "../ui/PageHeader";
import { syncView } from "./myWorkModel";

type SystemStatus = GreenLineSyncStatus["xero"];

/**
 * The page header of a work screen together with the selected entity's Xero and vWork freshness (UI-ALIGN-02). DEF-014:
 * the header keeps one line, with a badge for a system that needs attention; the times and run history open from it.
 * A failed sync is still warned about below the header. Syncing itself is the header's Sync Workflows action.
 */
export function SyncFreshness({
  api,
  entity,
  profile,
  header,
  dashboardUpdatedAt,
  onAccessDenied,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  header: PageHeaderProps;
  /** When the page last read the dashboard, which is not the same as a Xero or vWork sync. */
  dashboardUpdatedAt?: Date | null;
  onAccessDenied(): void;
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
  useRefreshOnSync(status.revalidate, entity.id);
  const systems: { name: string; system: SystemStatus }[] = status.data
    ? [
        { name: "Xero", system: status.data.xero },
        { name: "vWork", system: status.data.vwork },
      ]
    : [];
  const updated = dashboardUpdatedAt ? (
    <p className="page-sync-line">Dashboard updated {formatFetchTime(dashboardUpdatedAt)}</p>
  ) : null;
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
              {systems.length ? <SyncStatus systems={systems}>{updated}</SyncStatus> : updated}
            </section>
            {header.meta}
          </>
        }
      />
      {status.error ? (
        <div className="notice warning page-alert">
          <p>Sync status is unavailable. Try again.</p>
          <Button onClick={status.refresh}>Retry sync status</Button>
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
    </>
  );
}

/**
 * The closed line gives the older of the two sync times, so it never claims data is newer than either system's, and names
 * a system only when there is something to notice. Opening it shows each system's times and latest runs.
 */
function SyncStatus({
  systems,
  children,
}: {
  systems: { name: string; system: SystemStatus }[];
  children: ReactNode;
}) {
  const views = systems.map(({ name, system }) => ({ name, system, view: syncView(system) }));
  const times = views.flatMap(({ view }) => (view.lastSynced ? [view.lastSynced] : []));
  const oldest =
    times.length === views.length
      ? times.reduce((a, b) => (Date.parse(a) <= Date.parse(b) ? a : b))
      : null;
  return (
    <details className="sync-status">
      <summary>
        <span>
          {oldest ? (
            <>
              Data as at <time dateTime={oldest}>{formatFetchTime(oldest)}</time>
            </>
          ) : (
            "Sync time unknown"
          )}
        </span>
        {views.map(({ name, view }) =>
          view.label === "Synced" ? null : (
            <span key={name} className={`badge ${view.tone}`}>
              {name}: {view.label}
            </span>
          ),
        )}
      </summary>
      <div className="sync-status-panel">
        {views.map(({ name, system }) => (
          <SystemDetails key={name} name={name} system={system} />
        ))}
        {children}
      </div>
    </details>
  );
}

function SystemDetails({ name, system }: { name: string; system: SystemStatus }) {
  const view = syncView(system);
  const latest = system.latest;
  return (
    <div role="group" aria-label={`${name} data`}>
      <h2>{name}</h2>
      <p className="page-sync-line">
        {view.lastSynced ? (
          <span>
            {name} data as at{" "}
            <time dateTime={view.lastSynced}>{formatFetchTime(view.lastSynced)}</time>
          </span>
        ) : (
          <span>{name} sync time unknown</span>
        )}
        {view.label === "Synced" ? null : (
          <span className={`badge ${view.tone}`}>{view.label}</span>
        )}
      </p>
      <ul>
        {latest ? (
          <li>
            Latest sync: {latest.status.toLowerCase()}, started {formatFetchTime(latest.startedAt)}
            {latest.errorCode ? `. Error code ${latest.errorCode}` : ""}
          </li>
        ) : (
          <li>No sync has been recorded.</li>
        )}
        {system.lastFailure?.finishedAt ? (
          <li>Last failed sync finished {formatFetchTime(system.lastFailure.finishedAt)}</li>
        ) : null}
      </ul>
    </div>
  );
}
