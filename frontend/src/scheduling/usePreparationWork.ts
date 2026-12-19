import { useCallback, useEffect } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import type { PreparationTask } from "./contracts";

const retrying = (error: string | null | undefined) =>
  ["QUOTE_LINK_RETRY", "QUOTE_LINK_BUDGET_PAUSED"].includes(error ?? "");

export type DraftQuoteState = {
  /** blocked: the user must resolve it. waiting: the dashboard or Xero is still working. */
  kind: "open" | "blocked" | "waiting";
  message?: string;
};

/** DEF-003: what happened to the automatic draft quote, and what the user should do about it. */
export function draftQuoteState(task: PreparationTask): DraftQuoteState {
  const status = task.draftQuoteStatus;
  const error = task.draftQuoteError;
  if (status === "QUEUED" || status === "PENDING")
    return {
      kind: "waiting",
      message:
        error === "XERO_DAILY_BUDGET_RESERVED"
          ? "Draft creation is paused to preserve Xero's request allowance. The dashboard will retry."
          : "Creating the draft quote in Xero. Please wait before linking a quote.",
    };
  if (status === "UNKNOWN")
    return {
      kind: "blocked",
      message: `Xero did not confirm whether the draft was created. Check Xero${task.requestReference ? ` for ${task.requestReference}` : ""} before creating or linking a quote.`,
    };
  if (status === "FAILED")
    return {
      kind: "blocked",
      message:
        error === "FINANCIAL_ADMIN_NOT_CONFIGURED"
          ? "The draft could not be created because a Financial Admin is not configured for this entity. Ask a Director to set the finance owner, then prepare and link the quote in Xero."
          : error === "XERO_QUOTE_REJECTED"
            ? "Xero rejected the draft quote, so no quote was created. Create and link the quote in Xero."
            : error === "XERO_RATE_LIMITED"
              ? "Xero limited the request. Wait before preparing and linking the quote in Xero."
              : "The draft could not be created. Check the customer contact and Xero connection, then prepare and link the quote in Xero.",
    };
  if (status !== "CONFIRMED") return { kind: "open" };
  if (retrying(error))
    return {
      kind: "waiting",
      message:
        "Xero confirmed the draft, but linking is delayed. The dashboard will retry linking.",
    };
  if (error)
    return {
      kind: "blocked",
      message: `Xero created ${task.draftQuoteNumber ? `draft ${task.draftQuoteNumber}` : "a draft"}, but it could not be linked automatically. Review it in Xero, run Sync Workflows if needed, and link it to this visit. If you link a different quote, the created draft remains in Xero until you deal with it there.`,
    };
  return { kind: "waiting", message: "Xero confirmed the draft. Linking it to the visit…" };
}

/** Quote preparation shares My Work, while remaining separate from acceptance, follow-up and invoicing. */
export function usePreparationWork(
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
        return await api.preparationTasks(signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, onAccessDenied],
  );
  const scope = JSON.stringify([...allowedEntities].sort());
  const resource = useResource(
    `preparation:${subject}:${entityId ?? "all"}:${scope}`,
    load,
    enabled,
  );
  const tasks = (resource.data ?? [])
    .filter(
      (task) =>
        allowedEntities.includes(task.entityId) && (!entityId || task.entityId === entityId),
    )
    .slice(0, 500);
  const pending = tasks.some((task) => draftQuoteState(task).kind === "waiting");
  useEffect(() => {
    if (!pending) return;
    const timer = setInterval(resource.revalidate, 20000);
    return () => clearInterval(timer);
  }, [pending, resource.revalidate]);
  return { resource, tasks, truncated: (resource.data?.length ?? 0) > 500 };
}
