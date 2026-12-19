import { Button } from "../ui/Action";
import { useCallback, useId, useState } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import "./serviceRequests.css";

/**
 * DEF-010: confirms a deletion, or explains why the request cannot be deleted. The server decides both, and checks again
 * when deleting.
 */
export function DeleteRequestDialog({
  api,
  request,
  onClose,
  onDeleted,
  onAccessDenied,
}: {
  api: DashboardApi;
  request: { id: string; reference: string; customerName: string; entityName: string };
  onClose(): void;
  onDeleted(reference: string): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.deletion(request.id, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, request.id, onAccessDenied],
  );
  const resource = useResource(JSON.stringify(["request-deletion", request.id]), load);
  const check = resource.data;

  async function remove() {
    if (busy || !check?.deletable) return;
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.remove(request.id, check.version);
      onDeleted(request.reference);
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
      setBusy(false);
      // The request may have changed, so ask again what is allowed.
      resource.refresh();
    }
  }

  return (
    <Modal
      title={`Delete ${request.reference}`}
      className="request-modal"
      describedBy={`${ids}-subject`}
      onClose={() => !busy && onClose()}
    >
      <p id={`${ids}-subject`}>
        <strong>{request.customerName}</strong> · {request.entityName}
      </p>
      {error ? (
        <p role="alert" className="request-field-error">
          {error}
        </p>
      ) : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry check" />
      ) : !check ? (
        <p role="status">Checking linked records…</p>
      ) : check.deletable ? (
        <p>
          The request will be removed from lists, counts and search. Its history is kept for audit,
          and nothing in Xero or vWork changes. You cannot undo this from the dashboard.
        </p>
      ) : (
        <div role="alert">
          <p>This request cannot be deleted.</p>
          <ul className="consequences">
            {check.blockers.map((blocker) => (
              <li key={blocker}>{blocker}</li>
            ))}
          </ul>
          <p>Close the request instead to keep it and its records together.</p>
        </div>
      )}
      <div className="dialog-actions">
        <Button variant="tertiary" data-autofocus disabled={busy} onClick={onClose}>
          Cancel
        </Button>
        {check?.deletable ? (
          <Button variant="destructive" busy={busy} onClick={() => void remove()}>
            {busy ? "Deleting…" : "Delete request"}
          </Button>
        ) : null}
      </div>
    </Modal>
  );
}
