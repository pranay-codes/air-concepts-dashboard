import { Modal } from "../ui/Modal";

export type ContactChoice = { id: string; name: string };

/** SR-CONTACT-01: existing Xero contacts that look like the new customer; pick one or, if allowed, create a new contact. */
export function ContactMatchDialog({
  customerName,
  entityName,
  matches,
  busy,
  error,
  onUse,
  onCreate,
  onCancel,
}: {
  customerName: string;
  entityName: string;
  matches: ContactChoice[];
  busy: boolean;
  error: string;
  onUse(contact: ContactChoice): void;
  onCreate(): void;
  onCancel(): void;
}) {
  // Xero contact names are unique, so a contact with the same name cannot be created again.
  const exact = matches.some(
    (match) => match.name.trim().toLowerCase() === customerName.trim().toLowerCase(),
  );
  return (
    <Modal
      title="Xero already has this customer"
      className="request-contact-match"
      onClose={onCancel}
    >
      <section aria-label="Existing Xero contacts">
        <h2>Xero already has this customer</h2>
        <p>
          {entityName} has Xero contacts like “{customerName}”. Select the right one to link it to
          this request.
        </p>
        <ul className="request-contact-matches">
          {matches.map((match) => (
            <li key={match.id}>
              <span>{match.name}</span>
              <button
                type="button"
                disabled={busy}
                aria-label={`Use ${match.name}`}
                onClick={() => onUse(match)}
              >
                Use this contact
              </button>
            </li>
          ))}
        </ul>
        {exact ? (
          <p className="supporting">
            A contact with this exact name exists, so it cannot be created again. Select it, or
            cancel and change the customer name.
          </p>
        ) : null}
        {error ? <p role="alert">{error}</p> : null}
        <div className="action-row">
          {!exact ? (
            <button type="button" className="primary" disabled={busy} onClick={onCreate}>
              Create a new contact
            </button>
          ) : null}
          <button type="button" disabled={busy} onClick={onCancel}>
            Cancel
          </button>
        </div>
      </section>
    </Modal>
  );
}
