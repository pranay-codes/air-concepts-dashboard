import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { Failure } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import { markReasonLabels, type MarkSummary, type VworkJob } from "./contracts";
import { useState } from "react";

const outcomeLabels: Record<string, string> = {
  UPDATED: "Updated",
  ALREADY_INVOICED: "Already invoiced",
  NEEDS_REVIEW: "Needs review",
  FAILED: "Failed",
};

/**
 * GL-VJ-06: confirms and runs "Mark as Invoiced" for one or many jobs, then shows what happened to each job.
 * It never creates, approves or sends an invoice. The server checks each job against Xero on its own and marks every
 * completed job Invoiced, manually when Xero shows no sent invoice (AC-12, changed 8 December 2026).
 */
export function MarkInvoicedDialog({
  api,
  entityId,
  jobs,
  onClose,
  onFinished,
  onAccessDenied,
}: {
  api: DashboardApi;
  entityId: string;
  jobs: VworkJob[];
  onClose(): void;
  /** Called once a run has finished so the list can reload behind the summary. */
  onFinished(): void;
  onAccessDenied(): void;
}) {
  const action = useAction(`mark:${entityId}:${jobs.map((job) => job.id).join(",")}`);
  const [summary, setSummary] = useState<MarkSummary | null>(null);
  const names = new Map(jobs.map((job) => [job.id, job.reference || `vWork job ${job.id}`]));
  const many = jobs.length !== 1;

  async function run() {
    const result = await action.run(
      (signal) =>
        api.markVworkJobsInvoiced(
          entityId,
          jobs.map((job) => job.id),
          signal,
        ),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    if (result) {
      setSummary(result);
      onFinished();
    }
  }

  return (
    <Modal
      title={
        summary
          ? "Mark as Invoiced results"
          : many
            ? "Mark jobs as Invoiced"
            : "Mark job as Invoiced"
      }
      onClose={() => {
        if (!action.busy) onClose();
      }}
    >
      {summary ? (
        <>
          <dl className="detail-metadata" aria-label="Results summary">
            <div>
              <dt>Selected</dt>
              <dd>{summary.selected}</dd>
            </div>
            <div>
              <dt>Updated</dt>
              <dd>{summary.updated}</dd>
            </div>
            <div>
              <dt>Already invoiced</dt>
              <dd>{summary.alreadyInvoiced}</dd>
            </div>
            <div>
              <dt>Needs review</dt>
              <dd>{summary.needsReview}</dd>
            </div>
            <div>
              <dt>Failed</dt>
              <dd>{summary.failed}</dd>
            </div>
          </dl>
          <table className="data-grid">
            <caption>Result for each job</caption>
            <thead>
              <tr>
                <th scope="col">Job</th>
                <th scope="col">Result</th>
                <th scope="col">Detail</th>
              </tr>
            </thead>
            <tbody>
              {summary.results.map((row) => (
                <tr key={row.jobId}>
                  <th scope="row">{names.get(row.jobId) ?? row.jobId}</th>
                  <td>
                    <span
                      className={`badge ${row.outcome === "UPDATED" || row.outcome === "ALREADY_INVOICED" ? "success" : row.outcome === "FAILED" ? "error" : "warning"}`}
                    >
                      {outcomeLabels[row.outcome] ?? row.outcome}
                    </span>
                  </td>
                  <td className="wrap">
                    {row.reference ? `${row.reference} ` : ""}
                    {row.reason ? (markReasonLabels[row.reason] ?? "See the job for details.") : ""}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <div className="dialog-actions">
            <button type="button" className="primary" data-autofocus onClick={onClose}>
              Close
            </button>
          </div>
        </>
      ) : (
        <>
          <p>
            {many
              ? `Mark ${jobs.length} selected jobs as Invoiced?`
              : `Mark ${names.get(jobs[0]?.id ?? "") ?? "this job"} as Invoiced?`}
          </p>
          <p className="supporting">
            Each job is checked against Xero on its own and marked as Invoiced. A job without a sent
            Xero invoice is marked manually and recorded in its history. A note is added to the
            vWork job. No invoice is created, approved or sent from here.
          </p>
          {action.error ? <Failure error={action.error} /> : null}
          <div className="dialog-actions">
            <button
              type="button"
              className="primary"
              disabled={action.busy}
              onClick={() => void run()}
            >
              {action.busy
                ? "Checking Xero…"
                : many
                  ? `Mark ${jobs.length} jobs as Invoiced`
                  : "Mark as Invoiced"}
            </button>
            <button type="button" data-autofocus disabled={action.busy} onClick={onClose}>
              Cancel
            </button>
          </div>
        </>
      )}
    </Modal>
  );
}
