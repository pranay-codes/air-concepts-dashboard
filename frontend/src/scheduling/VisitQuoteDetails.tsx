import { useCallback } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { SavedQuoteDetails } from "../quotes/SavedQuoteDetails";
import { Failure } from "../ui/Feedback";

/** QP-03: the quote details of a completed visit, for review and correction. */
export function VisitQuoteDetails({
  api,
  entryId,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  entryId: string;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.visitQuotePreparation(entryId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entryId, onAccessDenied],
  );
  const resource = useResource(`quote-preparation:${entryId}`, load);
  return (
    <section aria-label="Quote details">
      <h3>Quote details</h3>
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry quote details" />
      ) : null}
      {resource.status === "loading" ? <p role="status">Loading quote details…</p> : null}
      {resource.data ? (
        <SavedQuoteDetails
          value={resource.data}
          canEdit
          onSave={(version, lines) => api.saveVisitQuotePreparation(entryId, { version, lines })}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
    </section>
  );
}
