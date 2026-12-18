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
    <button
      type="button"
      className="sync-action"
      disabled={sync.busy}
      onClick={() => void sync.start()}
    >
      {sync.busy ? (
        <>
          <span className="sync-spinner" aria-hidden="true" /> Syncing…
        </>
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
    </button>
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
          <summary aria-label="Workflow sync details">{sync.busy ? "Syncing…" : "Sync"}</summary>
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

/** Progress and the outcome, above the page content so they stay with the user across pages. */
export function SyncWorkflowsFeedback({ sync, held }: { sync: WorkflowSync; held: boolean }) {
  const { report } = sync;
  return (
    <div className="sync-feedback">
      <p role="status" className={sync.busy ? "supporting" : "visually-hidden"}>
        {sync.busy ? "Syncing workflows. You can keep working." : (report?.title ?? "")}
      </p>
      {held ? (
        <p className="notice information">
          Page data reloads after you save or discard your changes.
        </p>
      ) : null}
      {report && !sync.busy ? (
        <section
          aria-label="Sync result"
          className={`notice ${report.tone === "error" ? "error" : report.tone}`}
        >
          <p role={report.tone === "success" ? undefined : "alert"}>
            <strong>{report.title}</strong>
          </p>
          {report.lines.length ? (
            <ul>
              {report.lines.map((line) => (
                <li key={line}>{line}</li>
              ))}
            </ul>
          ) : null}
          <button type="button" onClick={sync.dismiss}>
            Dismiss
          </button>
        </section>
      ) : null}
    </div>
  );
}
