import { recordPath, Link } from "../ui/Action";
import { useCallback, useContext } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import type { RecordType } from "./contracts";
import { RequestNavigationContext } from "./navigation";
import "./serviceRequests.css";

/** Shows which service request a quote or job belongs to. Silent when it belongs to none. */
export function RequestChip({
  api,
  entityId,
  type,
  recordId,
}: {
  api: DashboardApi;
  entityId: string;
  type: RecordType;
  recordId: string;
}) {
  const navigation = useContext(RequestNavigationContext);
  const load = useCallback(
    (signal: AbortSignal) => api.serviceRequests!.recordLink(entityId, type, recordId, signal),
    [api, entityId, type, recordId],
  );
  const resource = useResource(
    JSON.stringify(["request-link", entityId, type, recordId]),
    load,
    !!api.serviceRequests && !!navigation,
  );
  const link = resource.data;
  if (!navigation || !link?.requestId) return null;
  const requestId = link.requestId;
  return (
    <p className="request-chip">
      Service request
      <Link
        href={recordPath("requests", entityId, requestId)}
        onNavigate={() => navigation.openRequest(entityId, requestId)}
      >
        {link.reference}
      </Link>
    </p>
  );
}
