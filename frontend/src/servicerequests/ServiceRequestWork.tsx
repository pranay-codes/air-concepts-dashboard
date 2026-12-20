import { useCallback } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";

/** One read for My Work: the requests waiting on the user, and which quotes belong to a request. */
export function useRequestWork(
  api: DashboardApi,
  subject: string,
  entityId: string | null,
  onAccessDenied: () => void,
  /** False where the page has nowhere to open a request. */
  enabled: boolean,
) {
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.myWork(entityId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, onAccessDenied],
  );
  return useResource(
    JSON.stringify(["request-work", subject, entityId]),
    load,
    enabled && !!api.serviceRequests,
  );
}
