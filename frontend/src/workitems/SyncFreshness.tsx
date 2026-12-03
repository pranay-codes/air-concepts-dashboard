import { useCallback } from "react";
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
 * The page header of a work screen together with the selected entity's Xero and vWork freshness: "data as at" lines in the
 * header, warnings and technical details below it (UI-ALIGN-02). Syncing itself is the header's Sync Workflows action.
 */
export function SyncFreshness({
  api,
  entity,
  profile,
  header,
  onAccessDenied,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  header: PageHeaderProps;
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
      />
      {status.error ? (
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
