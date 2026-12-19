import { Link, recordPath } from "../ui/Action";
import { formatFetchTime } from "../ui/format";
import { useMediaQuery } from "../ui/useMediaQuery";
import { nextActionLabels, reviewReasonLabel, vworkStatusLabels, type VworkJob } from "./contracts";

/** GL-VJ-08: the user's outstanding invoicing actions on vWork jobs, listed on My Work beside their quote work. */
export function VworkJobWork({
  jobs,
  scopeName,
  onOpen,
}: {
  jobs: VworkJob[];
  scopeName: string;
  onOpen(job: VworkJob): void;
}) {
  const compact = useMediaQuery("(width < 48rem)");
  const label = (job: VworkJob) => nextActionLabels[job.nextAction ?? ""] ?? "Review";
  const name = (job: VworkJob) => job.reference || `vWork job ${job.id}`;
  const note = (job: VworkJob) => reviewReasonLabel(job.reviewReason);
  const links = (job: VworkJob) => (
    <>
      {job.invoice?.url ? (
        <Link href={job.invoice.url} target="_blank" rel="noopener noreferrer">
          Xero invoice {job.invoice.number ?? ""}
        </Link>
      ) : null}
      {job.quote?.url ? (
        <Link href={job.quote.url} target="_blank" rel="noopener noreferrer">
          Xero quote {job.quote.quoteNumber}
        </Link>
      ) : null}
      {job.vworkUrl ? (
        <Link href={job.vworkUrl} target="_blank" rel="noopener noreferrer">
          vWork job
        </Link>
      ) : null}
    </>
  );
  const open = (job: VworkJob, className: string) => (
    <Link
      href={recordPath("vworkjobs", job.entityId, job.id)}
      id={`mywork-vwork-${job.entityId}-${job.id}`}
      className={className}
      aria-label={`${label(job)} ${name(job)}`}
      onNavigate={() => onOpen(job)}
    >
      {label(job)}
    </Link>
  );
  return (
    <section className="card" aria-labelledby="mywork-invoicing-title">
      <h2 id="mywork-invoicing-title">Invoicing actions</h2>
      <p className="supporting">
        Completed vWork jobs that need an invoice created, reviewed or checked.
      </p>
      {compact ? (
        <ul className="mywork-cards" aria-label="Invoicing actions">
          {jobs.map((job) => (
            <li key={`${job.entityId}:${job.id}`}>
              <article className="card mywork-card">
                <div className="mywork-card-head">
                  <h3>{name(job)}</h3>
                  <span className="badge information">{label(job)}</span>
                </div>
                <p>{job.customerName || "Customer not recorded"}</p>
                <p className="supporting">{job.entityName}</p>
                {note(job) ? <p className="supporting">{note(job)}</p> : null}
                <p className="supporting">
                  vWork: {vworkStatusLabels[job.vworkStatus] ?? job.vworkStatus}
                  {job.completedAt ? ` · completed ${formatFetchTime(job.completedAt)}` : ""}
                </p>
                <div className="stack-actions">{links(job)}</div>
                {open(job, "mywork-action")}
              </article>
            </li>
          ))}
        </ul>
      ) : (
        <div className="data-grid-scroll" role="region" aria-label="Invoicing actions" tabIndex={0}>
          <table className="data-grid">
            <caption>Invoicing actions · {scopeName}</caption>
            <thead>
              <tr>
                <th scope="col">Job</th>
                <th scope="col">Customer</th>
                <th scope="col">Completed</th>
                <th scope="col">Needs</th>
                <th scope="col">Assigned to</th>
                <th scope="col">Links</th>
                <th scope="col">Next action</th>
              </tr>
            </thead>
            <tbody>
              {jobs.map((job) => (
                <tr key={`${job.entityId}:${job.id}`}>
                  <th scope="row">
                    <Link
                      href={recordPath("vworkjobs", job.entityId, job.id)}
                      className="row-title"
                      aria-label={`Open ${name(job)}`}
                      onNavigate={() => onOpen(job)}
                    >
                      {name(job)}
                    </Link>
                    <span className="supporting">{job.entityName}</span>
                  </th>
                  <td className="wrap">{job.customerName || "Customer not recorded"}</td>
                  <td>{job.completedAt ? formatFetchTime(job.completedAt) : "Not recorded"}</td>
                  <td className="wrap">
                    <span className="badge information">{label(job)}</span>
                    {note(job) ? <span className="supporting">{note(job)}</span> : null}
                  </td>
                  <td>{job.owner?.displayName ?? "Unassigned"}</td>
                  <td className="wrap">
                    <div className="stack-actions">{links(job)}</div>
                  </td>
                  <td>{open(job, "row-action")}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
