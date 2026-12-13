import { useCallback, useEffect, useRef, useState } from "react";
import type { DashboardApi } from "../api/dashboard";
import { isAccessFailure } from "../api/client";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import type { RequestBooking } from "../servicerequests/navigation";

/** Only requests awaiting their first visit; the server applies eligibility before pagination. */
export function ScheduleRequestQueue({
  api,
  entityId,
  revision,
  onChoose,
  onAccessDenied,
}: {
  api: DashboardApi;
  entityId: string;
  revision: number;
  onChoose(booking: RequestBooking): void;
  onAccessDenied(): void;
}) {
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(1);
  const [error, setError] = useState<unknown>(null);
  const [choosing, setChoosing] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(text.trim());
      setPage(1);
    }, 300);
    return () => clearTimeout(timer);
  }, [text]);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.list(
          {
            entityId: entityId || null,
            filter: "UNSCHEDULED",
            status: "",
            search,
            page,
            sort: "CUSTOMER",
            direction: "ASC",
          },
          signal,
        );
      } catch (e) {
        if (!signal.aborted && isAccessFailure(e)) onAccessDenied();
        throw e;
      }
    },
    [api, entityId, search, page, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["unscheduled-requests", entityId, search, page, revision]),
    load,
    !!api.serviceRequests,
  );
  async function choose(id: string, expectedEntity: string) {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setChoosing(true);
    setError(null);
    try {
      const detail = await api.serviceRequests!.get(id, controller.signal);
      if (controller.signal.aborted) return;
      const s = detail.summary;
      if (s.entityId !== expectedEntity || (entityId && s.entityId !== entityId))
        throw new Error("Entity changed");
      onChoose({
        requestId: s.id,
        reference: s.reference,
        entityId: s.entityId,
        customerName: s.customerName,
        contactDetails: detail.contactDetails,
        siteAddress: s.siteAddress,
        description: s.issueDescription,
        contact: detail.contact
          ? { id: detail.contact.id, name: detail.contact.name ?? s.customerName }
          : null,
      });
    } catch (e) {
      if (!controller.signal.aborted) {
        setError(e);
        if (isAccessFailure(e)) onAccessDenied();
      }
    } finally {
      if (!controller.signal.aborted) setChoosing(false);
    }
  }
  return (
    <section className="schedule-search" aria-label="Unscheduled service requests">
      <h3>Unscheduled service requests</h3>
      <label>
        Search request or customer
        <input
          type="search"
          maxLength={100}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
      </label>
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry requests" />
      ) : null}
      {error ? (
        <Failure error={error} onRetry={() => setError(null)} label="Dismiss request error" />
      ) : null}
      {resource.status === "loading" || resource.status === "refreshing" ? (
        <p role="status">Loading requests…</p>
      ) : null}
      <ul>
        {resource.data?.items.map((row) => (
          <li key={row.id}>
            <button
              type="button"
              disabled={choosing}
              draggable={!choosing}
              onDragStart={(event) =>
                event.dataTransfer.setData(
                  "application/x-schedule-request",
                  JSON.stringify({ id: row.id, entityId: row.entityId }),
                )
              }
              onClick={() => void choose(row.id, row.entityId)}
            >
              <strong>{row.customerName}</strong>
              <span>
                {row.reference} · {row.entityName}
              </span>
              <span>{row.siteAddress}</span>
              <small>Drag to schedule · or select to schedule an assessment</small>
            </button>
          </li>
        ))}
      </ul>
      {resource.status === "success" && !resource.data?.items.length ? (
        <p>No unscheduled service requests on this page.</p>
      ) : null}
      {page > 1 || resource.data?.more ? (
        <div className="schedule-actions">
          <button type="button" disabled={page === 1} onClick={() => setPage((p) => p - 1)}>
            Previous results
          </button>
          <span>Page {page}</span>
          <button
            type="button"
            disabled={!resource.data?.more}
            onClick={() => setPage((p) => p + 1)}
          >
            Next results
          </button>
        </div>
      ) : null}
    </section>
  );
}
