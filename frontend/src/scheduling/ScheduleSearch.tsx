import { useCallback, useEffect, useState } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import type { ScheduleChoice } from "./contracts";

/** Bounded server search with all matching pages reachable and stale request cancellation. */
export function ScheduleSearch({
  api,
  entityId,
  type,
  onChoose,
  queue = false,
}: {
  api: DashboardApi;
  entityId: string;
  type: "JOBS" | "QUOTES";
  onChoose(choice: ScheduleChoice): void;
  queue?: boolean;
}) {
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(1);
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(text);
      setPage(1);
    }, 300);
    return () => clearTimeout(timer);
  }, [text]);
  const load = useCallback(
    (signal: AbortSignal) =>
      api.scheduleChoices(entityId, queue ? "UNSCHEDULED" : type, search, page, signal),
    [api, entityId, type, search, page, queue],
  );
  const resource = useResource(JSON.stringify([entityId, type, search, page]), load);
  const rows = resource.data?.items ?? [];
  return (
    <section
      aria-label={type === "JOBS" ? "Available operational jobs" : "Existing Xero quotes"}
      className="schedule-search"
    >
      <label>
        Search {type === "JOBS" ? "job number or customer" : "quote number or customer"}
        <input value={text} maxLength={100} onChange={(e) => setText(e.target.value)} />
      </label>
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry search" />
      ) : null}
      {resource.status === "loading" || resource.status === "refreshing" ? (
        <p role="status">Searching local records…</p>
      ) : null}
      <ul>
        {rows
          .filter((row) => !queue || row.schedulingStatus === "Unscheduled")
          .map((row) => (
            <li
              key={row.id}
              draggable={type === "JOBS"}
              onDragStart={(e) =>
                e.dataTransfer.setData("application/x-schedule-job", JSON.stringify(row))
              }
            >
              <button type="button" onClick={() => onChoose(row)}>
                {row.label} · {row.customerName || "Customer not recorded"}
                {row.schedulingStatus ? ` · ${row.schedulingStatus}` : ""}
              </button>
            </li>
          ))}
      </ul>
      {resource.status === "success" &&
      !rows.some((row) => !queue || row.schedulingStatus === "Unscheduled") ? (
        <p>No {queue ? "unscheduled jobs" : "matching records"} on this page.</p>
      ) : null}
      <div className="schedule-actions">
        <button type="button" disabled={page === 1} onClick={() => setPage((p) => p - 1)}>
          Previous results
        </button>
        <span>Page {page}</span>
        <button type="button" disabled={!resource.data?.more} onClick={() => setPage((p) => p + 1)}>
          Next results
        </button>
      </div>
    </section>
  );
}
