import { formatFetchTime } from "../ui/format";
import type { WorkflowSync } from "./useWorkflowSync";

/** The one sync control, in the application header, with the last time everything synced successfully. */
export function SyncWorkflowsControl({ sync }: { sync: WorkflowSync }) {
  if (!sync.visible) return null;
  return (
    <div className="sync-workflows">
      <button
        type="button"
        className="primary"
        disabled={sync.busy}
        onClick={() => void sync.start()}
      >
        {sync.busy ? (
          <>
            <span className="sync-spinner" aria-hidden="true" /> Syncing…
          </>
        ) : (
          "Sync Workflows"
        )}
      </button>
      <p className="supporting">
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
