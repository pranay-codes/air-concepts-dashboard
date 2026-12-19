import { recordPath, Link } from "../ui/Action";
import { useCallback } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import type { RequestSummary } from "./contracts";
import { actionLabels, flagLabels } from "./text";
import "./serviceRequests.css";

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

/** SR-FR-22: requests whose next action is the user's. */
export function ServiceRequestWork({
  items,
  truncated,
  onOpen,
}: {
  items: RequestSummary[];
  truncated: boolean;
  onOpen(entityId: string, requestId: string): void;
}) {
  if (!items.length) return null;
  return (
    <section className="card request-section" aria-labelledby="request-work-heading">
      <h2 id="request-work-heading">Service requests waiting on you</h2>
      <ul className="request-choices">
        {items.map((item) => (
          <li key={item.id}>
            <Link
              href={recordPath("requests", item.entityId, item.id)}
              onNavigate={() => onOpen(item.entityId, item.id)}
            >
              {item.reference} · {item.customerName} · {actionLabels[item.nextAction]} ·{" "}
              {item.entityName}
              {item.flags.includes("OVERDUE") ? ` · ${flagLabels.OVERDUE}` : ""}
            </Link>
          </li>
        ))}
      </ul>
      {truncated ? <p className="supporting">Open Requests to see the rest.</p> : null}
    </section>
  );
}
