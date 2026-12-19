import { Button, Link, recordPath } from "../ui/Action";
import { useCallback, useState } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Failure, Loading, Notice } from "../ui/Feedback";
import type { PersonWorkload, RequestAction, TaskKind, WorkloadTask } from "./contracts";
import { actionLabels, statusLabels } from "./text";
import "./serviceRequests.css";

const kindLabels: Record<TaskKind, string> = {
  REQUEST: "Request",
  QUOTE_FOLLOW_UP: "Quote",
  JOB: "Job",
  INVOICE: "Invoice",
};
const key = (row: PersonWorkload) => row.person?.id ?? "unassigned";
const name = (row: PersonWorkload) =>
  row.person ? `${row.person.name}${row.person.active ? "" : " (inactive)"}` : "Unassigned";

/** SR-FR-23, 29: who is assigned to which task, across requests, quote follow-ups, jobs and invoices. */
export function WorkloadPanel({
  api,
  subject,
  entityId,
  onAccessDenied,
  onOpenRequest,
  onOpenQuote,
  onOpenVworkJob,
}: {
  api: DashboardApi;
  subject: string;
  entityId: string | null;
  onAccessDenied(): void;
  onOpenRequest(entityId: string, requestId: string): void;
  onOpenQuote(entityId: string, itemId: string): void;
  onOpenVworkJob(entityId: string, vworkJobId: string): void;
}) {
  const [shown, setShown] = useState<string | null>(null);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.workload(entityId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, onAccessDenied],
  );
  const resource = useResource(JSON.stringify(["workload", subject, entityId]), load);
  useRefreshOnSync(resource.revalidate, entityId);
  const data = resource.data;
  const selected = data?.people.find((row) => key(row) === shown);

  function taskPath(task: WorkloadTask) {
    if (task.requestId) return recordPath("requests", task.entityId, task.requestId);
    if (task.externalId) return recordPath("vworkjobs", task.entityId, task.externalId);
    return recordPath("jobs", task.entityId, task.id);
  }

  function open(task: WorkloadTask) {
    if (task.requestId) onOpenRequest(task.entityId, task.requestId);
    else if (task.externalId) onOpenVworkJob(task.entityId, task.externalId);
    else onOpenQuote(task.entityId, task.id);
  }

  return (
    <section className="card request-section" aria-labelledby="workload-heading">
      <h2 id="workload-heading">Open work by person</h2>
      {resource.status === "loading" ? <Loading label="Loading workload…" /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry workload" />
      ) : null}
      {data ? (
        <>
          <p className="supporting">
            {data.open} open {data.open === 1 ? "request" : "requests"} · {data.unassigned}{" "}
            unassigned · {data.overdue} overdue
          </p>
          {data.byStatus.length ? (
            <ul className="request-statuses" aria-label="Open requests by status">
              {data.byStatus.map((row) => (
                <li key={row.status} className="badge neutral">
                  {statusLabels[row.status]}: {row.count}
                </li>
              ))}
            </ul>
          ) : null}
          {data.truncated ? (
            <Notice tone="warning">
              Only the first 1000 tasks are counted. Choose one entity to see the rest.
            </Notice>
          ) : null}
          {data.people.length ? (
            <div className="data-grid-scroll" role="region" aria-label="Workload" tabIndex={0}>
              <table className="data-grid">
                <caption className="visually-hidden">Open work by person</caption>
                <thead>
                  <tr>
                    <th scope="col">Person</th>
                    <th scope="col">Requests</th>
                    <th scope="col">Quote follow-ups</th>
                    <th scope="col">Jobs</th>
                    <th scope="col">Invoices</th>
                    <th scope="col">Overdue</th>
                  </tr>
                </thead>
                <tbody>
                  {data.people.map((row) => (
                    <tr key={key(row)}>
                      <th scope="row">
                        <Button
                          className="row-title"
                          aria-expanded={shown === key(row)}
                          aria-label={`Show tasks for ${name(row)}`}
                          onClick={() =>
                            setShown((current) => (current === key(row) ? null : key(row)))
                          }
                        >
                          {name(row)}
                        </Button>
                      </th>
                      <td>{row.requests}</td>
                      <td>{row.quotes}</td>
                      <td>{row.jobs}</td>
                      <td>{row.invoices}</td>
                      <td>{row.overdue}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <p>No open work.</p>
          )}
          {selected ? (
            <div>
              <h3>Tasks for {name(selected)}</h3>
              <ul className="request-choices">
                {selected.tasks.map((task) => (
                  <li key={`${task.kind}-${task.id}`}>
                    <Link href={taskPath(task)} onNavigate={() => open(task)}>
                      {[
                        `${kindLabels[task.kind]} ${task.label}`,
                        task.customerName,
                        actionLabels[task.action as RequestAction] ?? task.action,
                        task.entityName,
                        `${task.ageDays} ${task.ageDays === 1 ? "day" : "days"}`,
                        task.overdue ? "Overdue" : null,
                      ]
                        .filter(Boolean)
                        .join(" · ")}
                    </Link>
                  </li>
                ))}
              </ul>
            </div>
          ) : null}
        </>
      ) : null}
    </section>
  );
}
