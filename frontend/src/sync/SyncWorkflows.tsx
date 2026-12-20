import { Button } from "../ui/Action";
import { useEffect, useState } from "react";
import { formatFetchTime } from "../ui/format";
import type { WorkflowSync } from "./useWorkflowSync";

/** The one sync control, in the application header, with the last time everything synced successfully. */
export function SyncWorkflowsControl({ sync }: { sync: WorkflowSync }) {
  const [mobile, setMobile] = useState(
    () =>
      typeof window.matchMedia === "function" && window.matchMedia("(max-width: 767px)").matches,
  );
  useEffect(() => {
    if (typeof window.matchMedia !== "function") return;
    const media = window.matchMedia("(max-width: 767px)");
    const update = () => setMobile(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, []);
  if (!sync.visible) return null;
  const syncButton = (
    <Button
      className="sync-action"
      busy={sync.busy}
      disabled={sync.cooldownSeconds > 0}
      onClick={(event) => {
        // On a phone the panel is a popover; close it so it does not cover the page while the sync runs.
        event.currentTarget.closest("details")?.removeAttribute("open");
        void sync.start();
      }}
    >
      {sync.busy ? (
        <>
          <span className="sync-spinner" aria-hidden="true" /> Syncing…
        </>
      ) : sync.cooldownSeconds > 0 ? (
        <>Sync available in {formatWait(sync.cooldownSeconds)}</>
      ) : (
        <>
          <svg
            aria-hidden="true"
            viewBox="0 0 24 24"
            width="18"
            height="18"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
          >
            <path d="M20 7v5h-5M4 17v-5h5" />
            <path d="M5.5 9a7 7 0 0 1 12-2L20 12M4 12l2.5 5a7 7 0 0 0 12-2" />
          </svg>{" "}
          Sync Workflows
        </>
      )}
    </Button>
  );
  const syncTime = (
    <p className="supporting sync-time">
      {sync.lastSuccessfulAt ? (
        <>
          Last successful sync:{" "}
          <time dateTime={sync.lastSuccessfulAt}>{formatFetchTime(sync.lastSuccessfulAt)}</time>
        </>
      ) : sync.freshness === "known" ? (
        "No fully successful sync yet"
      ) : sync.freshness === "unavailable" ? (
        "Last successful sync unavailable"
      ) : (
        "Checking last sync…"
      )}
    </p>
  );
  return (
    <div className="sync-workflows">
      {mobile ? (
        <details
          className="mobile-sync"
          onKeyDown={(event) => {
            if (event.key === "Escape") {
              event.currentTarget.open = false;
              event.currentTarget.querySelector("summary")?.focus();
            }
          }}
        >
          <summary aria-label="Workflow sync details">
            {sync.busy
              ? "Syncing…"
              : sync.cooldownSeconds > 0
                ? formatWait(sync.cooldownSeconds)
                : "Sync"}
          </summary>
          <div className="mobile-sync-panel">
            {syncButton}
            {syncTime}
          </div>
        </details>
      ) : (
        <div className="desktop-sync">
          {syncButton}
          <details
            className="sync-details"
            onKeyDown={(event) => {
              if (event.key === "Escape") {
                event.currentTarget.open = false;
                event.currentTarget.querySelector("summary")?.focus();
              }
            }}
          >
            <summary>Sync details</summary>
            <div className="sync-details-panel">{syncTime}</div>
          </details>
        </div>
      )}
    </div>
  );
}

/** Waits are shown as m:ss so the button does not change width every second. */
function formatWait(seconds: number) {
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

/** The outcome appears as a toast. Only the held-reload state, which lasts while the user edits, stays in the page. */
export function SyncWorkflowsFeedback({ held }: { held: boolean }) {
  return held ? (
    <p className="notice information sync-held" role="status">
      Page data reloads after you save or discard your changes.
    </p>
  ) : null;
}
