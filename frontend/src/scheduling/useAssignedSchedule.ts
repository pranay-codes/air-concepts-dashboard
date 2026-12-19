import { useCallback } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { useRefreshOnSync } from "../sync/syncRevision";

/**
 * My Work: every open appointment or work period assigned to the user, until it is completed or cancelled.
 * A service request's visit appears for every assigned employee, not only the one who owns the request.
 */
export function useAssignedSchedule(
  api: DashboardApi,
  subject: string,
  entityId: string | null,
  allowedEntities: string[],
  onAccessDenied: () => void,
  enabled: boolean,
) {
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
  const resource = useResource(
    `assigned-schedule:${subject}:${entityId ?? "all"}:${scope}`,
    load,
    enabled,
  );
  useRefreshOnSync(resource.revalidate, entityId);
  const entries = (resource.data ?? [])
    .filter(
      (entry) =>
        allowedEntities.includes(entry.entityId) && (!entityId || entry.entityId === entityId),
    )
    .slice(0, 500);
  return { resource, entries, truncated: (resource.data?.length ?? 0) > 500 };
}
