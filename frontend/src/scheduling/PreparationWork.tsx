import { recordPath, Link } from "../ui/Action";
import { useCallback, useContext, useEffect } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import { dateLabel, localInput } from "./calendarModel";
import { isAccessFailure } from "../api/client";
import { RequestNavigationContext } from "../servicerequests/navigation";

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
  const navigation = useContext(RequestNavigationContext);
  const resource = useResource(`preparation:${subject}:${entityId ?? "all"}:${scope}`, load);
  const tasks =
    resource.data?.filter(
      (t) => allowedEntities.includes(t.entityId) && (!entityId || t.entityId === entityId),
    ) ?? [];
  const pending = tasks.some(
    (task) =>
      task.draftQuoteStatus === "QUEUED" ||
      task.draftQuoteStatus === "PENDING" ||
      (task.draftQuoteStatus === "CONFIRMED" &&
        (!task.draftQuoteError ||
          ["QUOTE_LINK_RETRY", "QUOTE_LINK_BUDGET_PAUSED"].includes(task.draftQuoteError))),
  );
  useEffect(() => {
    if (!pending) return;
    const timer = setInterval(resource.revalidate, 20000);
    return () => clearInterval(timer);
  }, [pending, resource.revalidate]);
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
            <Link
              href={recordPath("scheduling", task.entityId, task.entryId)}
              onNavigate={() => onOpen(task.entityId, task.entryId)}
            >
              Prepare quote · {task.customerName} · {task.entityName} ·{" "}
              {dateLabel(localInput(task.startsAt).slice(0, 10))}
            </Link>
            {navigation &&
            task.serviceRequestId &&
            (task.draftQuoteStatus === "FAILED" || task.draftQuoteStatus === "UNKNOWN") ? (
              <Link
                href={recordPath("requests", task.entityId, task.serviceRequestId!)}
                onNavigate={() => navigation.openRequest(task.entityId, task.serviceRequestId!)}
              >
                Open service request {task.requestReference}
              </Link>
            ) : null}
            {task.draftQuoteStatus === "QUEUED" || task.draftQuoteStatus === "PENDING" ? (
              <p role="status">
                {task.draftQuoteError === "XERO_DAILY_BUDGET_RESERVED"
                  ? "Draft creation is paused to preserve Xero's request allowance. The dashboard will retry."
                  : "Creating the draft quote in Xero. Please wait before linking a quote."}
              </p>
            ) : task.draftQuoteStatus === "UNKNOWN" ? (
              <p role="alert">
                Xero did not confirm whether the draft was created. Check Xero
                {task.requestReference ? ` for ${task.requestReference}` : ""} before creating or
                linking a quote.
              </p>
            ) : task.draftQuoteStatus === "FAILED" ? (
              <p role="alert">
                {task.draftQuoteError === "FINANCIAL_ADMIN_NOT_CONFIGURED"
                  ? "The draft could not be created because a Financial Admin is not configured for this entity. Ask a Director to set the finance owner, then prepare and link the quote in Xero."
                  : task.draftQuoteError === "XERO_QUOTE_REJECTED"
                    ? "Xero rejected the draft quote, so no quote was created. Create and link the quote in Xero."
                    : task.draftQuoteError === "XERO_RATE_LIMITED"
                      ? "Xero limited the request. Wait before preparing and linking the quote in Xero."
                      : "The draft could not be created. Check the customer contact and Xero connection, then prepare and link the quote in Xero."}
              </p>
            ) : task.draftQuoteStatus === "CONFIRMED" &&
              ["QUOTE_LINK_RETRY", "QUOTE_LINK_BUDGET_PAUSED"].includes(
                task.draftQuoteError ?? "",
              ) ? (
              <p role="status">
                Xero confirmed the draft, but linking is delayed. The dashboard will retry linking.
              </p>
            ) : task.draftQuoteStatus === "CONFIRMED" && task.draftQuoteError ? (
              <p role="alert">
                Xero created {task.draftQuoteNumber ? `draft ${task.draftQuoteNumber}` : "a draft"},
                but it could not be linked automatically. Review it in Xero, run Sync Workflows if
                needed, and link it to this visit. If you link a different quote, the created draft
                remains in Xero until you deal with it there.
              </p>
            ) : task.draftQuoteStatus === "CONFIRMED" ? (
              <p role="status">Xero confirmed the draft. Linking it to the visit…</p>
            ) : null}
          </li>
        ))}
      </ul>
    </section>
  );
}
