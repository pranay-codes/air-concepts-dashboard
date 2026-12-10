import { useCallback } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import { dateLabel, localInput } from "./calendarModel";
import { isAccessFailure } from "../api/client";

/** Quote preparation shares My Work, while remaining separate from acceptance/follow-up/invoicing. */
export function PreparationWork({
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
        return await api.preparationTasks(signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, onAccessDenied],
  );
  const scope = JSON.stringify([...allowedEntities].sort());
  const resource = useResource(`preparation:${subject}:${entityId ?? "all"}:${scope}`, load);
  const tasks =
    resource.data?.filter(
      (t) => allowedEntities.includes(t.entityId) && (!entityId || t.entityId === entityId),
    ) ?? [];
  return (
    <section className="card">
      <h2>Quotes to prepare</h2>
      {resource.error ? (
        <Failure
          error={resource.error}
          onRetry={resource.refresh}
          label="Retry quote preparation tasks"
        />
      ) : null}
      {resource.status === "loading" ? <p role="status">Loading quote preparation tasks…</p> : null}
      {resource.data && !tasks.length ? <p>No quotes are awaiting your preparation.</p> : null}
      {(resource.data?.length ?? 0) > 500 ? (
        <p role="alert">Only the first 500 tasks are shown.</p>
      ) : null}
      <ul>
        {tasks.slice(0, 500).map((task) => (
          <li key={task.entryId}>
            <button type="button" onClick={() => onOpen(task.entityId, task.entryId)}>
              Prepare quote · {task.customerName} · {task.entityName} ·{" "}
              {dateLabel(localInput(task.startsAt).slice(0, 10))}
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}
