import { recordPath, Link } from "../ui/Action";
import { useCallback } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { isAccessFailure } from "../api/client";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Failure } from "../ui/Feedback";
import { dateLabel, localInput } from "./calendarModel";

/**
 * My Work: every open appointment or work period assigned to the user, until it is completed or cancelled.
 * A service request's visit appears here for every assigned employee, not only the one who owns the request.
 */
export function AssignedSchedule({
  api,
  subject,
  entityId,
  onOpen,
  allowedEntities,
  onAccessDenied,
}: {
  api: DashboardApi;
  subject: string;
  entityId: string | null;
  onOpen(entity: string, id: string): void;
  allowedEntities: string[];
  onAccessDenied(): void;
}) {
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.assignedSchedule(signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, onAccessDenied],
  );
  const scope = JSON.stringify([...allowedEntities].sort());
  const resource = useResource(`assigned-schedule:${subject}:${entityId ?? "all"}:${scope}`, load);
  useRefreshOnSync(resource.revalidate, entityId);
  const entries =
    resource.data?.filter(
      (entry) =>
        allowedEntities.includes(entry.entityId) && (!entityId || entry.entityId === entityId),
    ) ?? [];
  if (resource.data && !entries.length && !resource.error) return null;
  return (
    <section className="card" aria-labelledby="assigned-schedule-heading">
      <h2 id="assigned-schedule-heading">Scheduled for you</h2>
      {resource.error ? (
        <Failure
          error={resource.error}
          onRetry={resource.refresh}
          label="Retry scheduled appointments"
        />
      ) : null}
      {resource.status === "loading" ? <p role="status">Loading your appointments…</p> : null}
      {(resource.data?.length ?? 0) > 500 ? (
        <p role="alert">Only the first 500 appointments are shown.</p>
      ) : null}
      <ul>
        {entries.slice(0, 500).map((entry) => (
          <li key={entry.id}>
            <Link
              href={recordPath("scheduling", entry.entityId, entry.id)}
              onNavigate={() => onOpen(entry.entityId, entry.id)}
            >
              {entry.kind === "QUOTING" ? "Quoting appointment" : "Work period"} ·{" "}
              {entry.customerName} · {entry.entityName} ·{" "}
              {dateLabel(localInput(entry.startsAt).slice(0, 10))}{" "}
              {localInput(entry.startsAt).slice(11, 16)}
              {entry.serviceRequestReference ? ` · ${entry.serviceRequestReference}` : ""}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
