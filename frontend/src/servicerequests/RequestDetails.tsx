import { Link, Button } from "../ui/Action";
import { Notice } from "../ui/Feedback";
import { formatDate } from "../ui/format";
import type { ContactResult, RequestDetail } from "./contracts";
import { sourceLabels } from "./text";

/** What was reported, and the customer's Xero contact (SR-FR-27, 28). */
export function RequestDetails({
  detail,
  busy,
  matches,
  onCreateContact,
  onLinkMatch,
}: {
  detail: RequestDetail;
  busy: boolean;
  matches: ContactResult["matches"] | null;
  onCreateContact(confirmNew: boolean): void;
  onLinkMatch(contactId: string): void;
}) {
  const { summary, contactFields } = detail;
  const contact = [
    ["Contact name", contactFields.name],
    ["Email", contactFields.email],
    ["Phone", contactFields.phone],
    ["Mobile", contactFields.mobile],
  ].filter(([, value]) => value);
  const exactMatch = matches?.some(
    (match) => match.name.trim().toLowerCase() === summary.customerName.trim().toLowerCase(),
  );
  return (
    <section className="card request-section" aria-labelledby="request-details-heading">
      <h2 id="request-details-heading">Details</h2>
      <p className="request-text">{summary.issueDescription}</p>
      <dl className="request-facts">
        {contact.length ? (
          contact.map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd className="request-text">{value}</dd>
            </div>
          ))
        ) : (
          <div>
            <dt>Contact</dt>
            <dd className="request-text">{detail.contactDetails}</dd>
          </div>
        )}
        <div>
          <dt>Arrived by</dt>
          <dd>{sourceLabels[detail.source]}</dd>
        </div>
        <div>
          <dt>Preferred visit</dt>
          <dd>{formatDate(detail.preferredDate)}</dd>
        </div>
        <div>
          <dt>Equipment</dt>
          <dd>{detail.equipmentNote || "Not recorded"}</dd>
        </div>
        {detail.notes ? (
          <div>
            <dt>Notes</dt>
            <dd className="request-text">{detail.notes}</dd>
          </div>
        ) : null}
      </dl>
      {detail.contact ? (
        <p>
          Xero contact: {detail.contact.name ?? "Linked"}.{" "}
          {detail.contact.xeroUrl ? (
            <Link href={detail.contact.xeroUrl} target="_blank" rel="noreferrer">
              Open in Xero<span className="visually-hidden"> (new tab)</span>
            </Link>
          ) : null}
        </p>
      ) : (
        <p>
          No Xero contact linked.{" "}
          {detail.capabilities.createContact ? (
            <Button busy={busy} onClick={() => onCreateContact(false)}>
              Create in Xero
            </Button>
          ) : null}
        </p>
      )}
      {matches ? (
        <Notice tone="warning">
          <p>Xero already has contacts with a similar name. Link one instead of duplicating it:</p>
          <div className="action-row">
            {matches.map((match) => (
              <Button key={match.id} busy={busy} onClick={() => onLinkMatch(match.id)}>
                Link {match.name}
              </Button>
            ))}
            {!exactMatch ? (
              <Button busy={busy} onClick={() => onCreateContact(true)}>
                Create new anyway
              </Button>
            ) : null}
          </div>
        </Notice>
      ) : null}
    </section>
  );
}
