import { Button, recordPath, Link } from "../ui/Action";
import type { ReactNode } from "react";
import { InvoiceLink } from "../invoices/InvoiceLink";
import { ActionMenu } from "../ui/ActionMenu";
import { formatDate, formatFetchTime } from "../ui/format";
import { vworkJobIssueText } from "../workitems/vworkJobIssue";
import { activityLabel } from "../scheduling/jobTypes";
import {
  awaitingVworkJob,
  type RecordType,
  type RequestDetail,
  type Timeline,
  type VisitInvoice,
} from "./contracts";
import { QuoteDescription } from "./QuoteDescription";
import { outcomeLabels, recordTypeLabels, sentence, statusLabels } from "./text";

/** BUG-02: where a chargeable visit's own invoice has got to. */
function invoiceLocksVisit(invoice: VisitInvoice) {
  return (
    invoice.state !== "FAILED" ||
    !!invoice.invoiceId ||
    ![
      "AUTOMATIC_INVOICES_OFF",
      "INVOICE_CREATE_UNAVAILABLE",
      "XERO_CONTACT_REQUIRED",
      "XERO_INVOICE_REJECTED",
    ].includes(invoice.errorCode ?? "")
  );
}

function VisitInvoiceLine({ invoice }: { invoice: VisitInvoice }) {
  if (invoice.state === "QUEUED" || invoice.state === "PENDING")
    return <p className="supporting">The draft invoice is being created in Xero.</p>;
  if (invoice.state !== "CREATED")
    return (
      <p className="notice warning">
        {invoiceLocksVisit(invoice)
          ? "Xero did not confirm the draft invoice. Check Xero before creating one by hand."
          : invoice.errorCode === "AUTOMATIC_INVOICES_OFF"
            ? "Automatic draft invoices are off for this entity. Create the invoice in Xero."
            : invoice.errorCode === "XERO_CONTACT_REQUIRED"
              ? "No draft invoice was created because there is no current Xero contact. Create the invoice in Xero."
              : "The draft invoice could not be created. Create it in Xero."}
      </p>
    );
  const text = `Invoice ${invoice.invoiceNumber ?? "draft"}`;
  return (
    <p>
      {invoice.invoiceUrl ? (
        <Link href={invoice.invoiceUrl} target="_blank" rel="noreferrer">
          Open {text} in Xero
        </Link>
      ) : (
        text
      )}
      {invoice.invoiceStatus ? ` · ${sentence(invoice.invoiceStatus)}` : ""}
    </p>
  );
}

/** The records on a request (SR-FR-09), its merged activity and the customer's other requests. */
export function RequestRecords({
  detail,
  timeline,
  busy,
  onUnlink,
  onOpenQuote,
  onOpenVworkJob,
  onOpenSchedule,
  onOpenRequest,
  quoteAction,
  canEditQuotes = false,
  onEditPreparation,
}: {
  detail: RequestDetail;
  timeline: Timeline;
  busy: boolean;
  onUnlink(type: RecordType, recordId: string, label: string): void;
  onOpenQuote(entityId: string, itemId: string, edit?: boolean): void;
  onOpenVworkJob(entityId: string, vworkJobId: string): void;
  onOpenSchedule(entityId: string, entryId: string): void;
  onOpenRequest(id: string): void;
  quoteAction?: ReactNode;
  canEditQuotes?: boolean;
  /** Present while visit details can still be edited, before a quote exists. */
  onEditPreparation?(): void;
}) {
  const entityId = detail.summary.entityId;
  const removeButton = (type: RecordType, recordId: string, label: string) =>
    detail.capabilities.unlink ? (
      <Button
        variant="text"
        destructive
        disabled={busy}
        aria-label={`Remove ${label} from request`}
        onClick={() => onUnlink(type, recordId, label)}
      >
        Remove
      </Button>
    ) : null;

  return (
    <>
      <div className="request-columns">
        <section className="card request-section" aria-labelledby="request-visits-heading">
          <h2 id="request-visits-heading">Appointments</h2>
          {detail.appointments.length ? (
            <ul className="request-records">
              {detail.appointments.map((visit) => {
                const when = formatFetchTime(visit.startsAt);
                return (
                  <li key={visit.id}>
                    <div className="request-record-head">
                      <Link
                        href={recordPath("scheduling", entityId, visit.id)}
                        className="row-title"
                        aria-label={`Open appointment ${when}`}
                        onNavigate={() => onOpenSchedule(entityId, visit.id)}
                      >
                        {when}
                      </Link>
                      <span className="badge neutral">{sentence(visit.status)}</span>
                      {visit.invoice && invoiceLocksVisit(visit.invoice)
                        ? null
                        : removeButton("APPOINTMENT", visit.id, `appointment ${when}`)}
                    </div>
                    <p className="supporting">
                      {activityLabel(visit)}
                      {visit.employeeNames.length ? ` · ${visit.employeeNames.join(", ")}` : ""}
                    </p>
                    {visit.outcome ? (
                      <p>
                        Outcome: {outcomeLabels[visit.outcome] ?? sentence(visit.outcome)}
                        {visit.chargeable ? " · Chargeable visit" : ""}
                      </p>
                    ) : null}
                    {visit.findings ? <p className="request-text">{visit.findings}</p> : null}
                    {awaitingVworkJob(visit) ? (
                      <p className="notice warning">
                        The vWork job has not been created yet. Open the appointment to see why and
                        try again.
                      </p>
                    ) : null}
                    {visit.invoice ? <VisitInvoiceLine invoice={visit.invoice} /> : null}
                  </li>
                );
              })}
            </ul>
          ) : (
            <p className="supporting">No appointments yet.</p>
          )}
        </section>

        <section className="card request-section" aria-labelledby="request-quotes-heading">
          <h2 id="request-quotes-heading">Quotes</h2>
          {detail.quotes.length ? (
            <ul className="request-records">
              {detail.quotes.map((quote) => (
                <li key={quote.id}>
                  <div className="request-record-head">
                    {quote.removed ? (
                      <strong>{quote.quoteNumber}</strong>
                    ) : (
                      <Link
                        href={recordPath("jobs", entityId, quote.id)}
                        className="row-title"
                        aria-label={`Open quote ${quote.quoteNumber}`}
                        onNavigate={() => onOpenQuote(entityId, quote.id)}
                      >
                        {quote.quoteNumber}
                      </Link>
                    )}
                    {quote.removed ? (
                      <span className="badge neutral">Removed from dashboard</span>
                    ) : null}
                    {!quote.removed && quote.archived ? (
                      <span className="badge neutral">Archived</span>
                    ) : null}
                    {!quote.removed && quote.xeroStatus ? (
                      <span className="badge neutral">{sentence(quote.xeroStatus)}</span>
                    ) : null}
                    {!quote.removed && quote.expired ? (
                      <span className="badge warning">Expired</span>
                    ) : null}
                  </div>
                  {!quote.removed && vworkJobIssueText(quote.vworkJobIssue) ? (
                    <p className="notice warning">{vworkJobIssueText(quote.vworkJobIssue)}</p>
                  ) : null}
                  {quote.removed ? (
                    <p className="supporting">
                      Retained here as request history. The quote remains in Xero.
                    </p>
                  ) : null}
                  {!quote.removed ? (
                    <QuoteDescription text={quote.description} quoteNumber={quote.quoteNumber} />
                  ) : null}
                  {!quote.removed ? (
                    <p className="supporting">
                      {[
                        quote.expiryDate ? `Expires ${formatDate(quote.expiryDate)}` : null,
                        quote.followUpDate ? `Follow up ${formatDate(quote.followUpDate)}` : null,
                        quote.owner ? `Assigned to ${quote.owner.name}` : "No quote owner",
                      ]
                        .filter(Boolean)
                        .join(" · ")}
                    </p>
                  ) : null}
                  <div className="request-record-actions">
                    {quote.removed ? null : (
                      <Link
                        href={recordPath("jobs", entityId, quote.id)}
                        aria-label={`View quote ${quote.quoteNumber}`}
                        onNavigate={() => onOpenQuote(entityId, quote.id)}
                      >
                        View
                      </Link>
                    )}
                    {canEditQuotes &&
                    !quote.removed &&
                    !quote.archived &&
                    quote.xeroStatus === "DRAFT" ? (
                      <Button
                        variant="text"
                        aria-label={`Edit quote ${quote.quoteNumber}`}
                        onClick={() => onOpenQuote(entityId, quote.id, true)}
                      >
                        Edit
                      </Button>
                    ) : null}
                    {quote.xeroUrl &&
                    (quote.xeroStatus === "DRAFT" || quote.xeroStatus === "SENT") ? (
                      <Link href={quote.xeroUrl} target="_blank" rel="noreferrer">
                        Edit in Xero
                        <span className="visually-hidden">
                          {" "}
                          (quote {quote.quoteNumber}, new tab)
                        </span>
                      </Link>
                    ) : null}
                    {detail.capabilities.unlink ? (
                      <ActionMenu
                        label={`More actions for quote ${quote.quoteNumber}`}
                        disabled={busy}
                        actions={[
                          {
                            label: "Remove Quote",
                            name: `Remove quote ${quote.quoteNumber} from request`,
                            destructive: true,
                            run: () => onUnlink("QUOTE", quote.id, `quote ${quote.quoteNumber}`),
                          },
                        ]}
                      />
                    ) : null}
                  </div>
                </li>
              ))}
            </ul>
          ) : (
            <p className="supporting">
              No active quote shown. Removed quotes remain available in Xero.
            </p>
          )}
          {onEditPreparation ? (
            <div className="request-quote-create">
              <Button onClick={onEditPreparation}>Edit quote details</Button>
            </div>
          ) : null}
          {quoteAction}
        </section>

        <section className="card request-section" aria-labelledby="request-jobs-heading">
          <h2 id="request-jobs-heading">Jobs and invoices</h2>
          {detail.jobs.length ? (
            <ul className="request-records">
              {detail.jobs.map((job) => {
                const name = job.reference || job.vworkJobId;
                return (
                  <li key={job.id}>
                    <div className="request-record-head">
                      <Link
                        href={recordPath("vworkjobs", entityId, job.vworkJobId)}
                        className="row-title"
                        aria-label={`Open job ${name}`}
                        onNavigate={() => onOpenVworkJob(entityId, job.vworkJobId)}
                      >
                        Job {name}
                      </Link>
                      {job.vworkStatus ? (
                        <span className="badge neutral">
                          {sentence(job.vworkStatus.toUpperCase())}
                        </span>
                      ) : null}
                      {removeButton("JOB", job.id, `job ${name}`)}
                    </div>
                    <p className="supporting">
                      {job.workerName ?? "No worker"} ·{" "}
                      {job.scheduled ? "Scheduled" : "Not scheduled"}
                    </p>
                    {job.invoiceNumber ? (
                      <p className="request-record-head">
                        <span>
                          Invoice{" "}
                          <InvoiceLink
                            entityId={entityId}
                            invoiceId={job.invoiceId}
                            number={job.invoiceNumber}
                            className="row-title"
                          />
                        </span>
                        {job.invoiceStatus ? (
                          <span className="badge neutral">{sentence(job.invoiceStatus)}</span>
                        ) : null}
                      </p>
                    ) : (
                      <p>
                        {job.invoicingStatus ? sentence(job.invoicingStatus) : "No invoice yet"}
                      </p>
                    )}
                    {job.invoiceUrl ? (
                      <p>
                        <Link href={job.invoiceUrl} target="_blank" rel="noreferrer">
                          Edit in Xero
                          <span className="visually-hidden">
                            {" "}
                            (invoice {job.invoiceNumber ?? `for job ${name}`}, new tab)
                          </span>
                        </Link>
                      </p>
                    ) : null}
                  </li>
                );
              })}
            </ul>
          ) : (
            <p className="supporting">No job yet.</p>
          )}
        </section>
      </div>

      <section className="card request-section" aria-labelledby="request-history-heading">
        <h2 id="request-history-heading">Activity</h2>
        {timeline.items.length ? (
          <ol className="request-records">
            {timeline.items.map((item, index) => (
              <li key={`${item.at}-${index}`}>
                <p>
                  {sentence(item.eventType)}
                  {item.recordType !== "REQUEST"
                    ? ` · ${recordTypeLabels[item.recordType as RecordType] ?? sentence(item.recordType)}`
                    : ""}
                  {item.recordLabel ? ` ${item.recordLabel}` : ""}
                </p>
                <p className="supporting">
                  {item.actorName ?? "Dashboard"} · {formatFetchTime(item.at)}
                </p>
              </li>
            ))}
          </ol>
        ) : (
          <p className="supporting">No activity recorded.</p>
        )}
        {timeline.truncated ? (
          <p className="supporting">Only the latest activity is shown.</p>
        ) : null}
      </section>

      {detail.customerHistory.length ? (
        <section className="card request-section" aria-labelledby="request-customer-heading">
          <h2 id="request-customer-heading">Other requests from this customer</h2>
          <ul className="request-records">
            {detail.customerHistory.map((item) => (
              <li key={item.id}>
                <Link
                  href={recordPath("requests", entityId, item.id)}
                  className="row-title"
                  onNavigate={() => onOpenRequest(item.id)}
                >
                  {item.reference}
                </Link>
                <p className="supporting">
                  {statusLabels[item.status]} · {formatFetchTime(item.createdAt)} ·{" "}
                  {item.issueDescription}
                </p>
              </li>
            ))}
          </ul>
        </section>
      ) : null}
    </>
  );
}
