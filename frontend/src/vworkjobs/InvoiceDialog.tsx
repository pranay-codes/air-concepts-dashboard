import { Button } from "../ui/Action";
import { useCallback, useId, useState, type FormEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { formatMoney } from "../ui/format";
import { Modal } from "../ui/Modal";
import type { Billing, ContactOption, InvoiceReview, VworkJob } from "./contracts";

type Line = {
  description: string;
  quantity: string;
  unitAmount: string;
  accountCode: string;
  taxType: string;
};
const emptyLine = (): Line => ({
  description: "",
  quantity: "1",
  unitAmount: "",
  accountCode: "",
  taxType: "",
});

/**
 * GL-VJ-05: reviews and creates the draft Xero invoice for a completed job. It is only ever opened by a person. A job with a quote
 * uses the accepted quote; a job without one needs the user to supply or confirm every billing value, and nothing is defaulted.
 */
export function InvoiceDialog({
  api,
  job,
  onClose,
  onDone,
  onAccessDenied,
}: {
  api: DashboardApi;
  job: VworkJob;
  onClose(): void;
  onDone(outcome: "CREATED" | "LINKED_EXISTING"): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const action = useAction(`invoice:${job.entityId}:${job.id}:${job.version}`);
  const search = useAction(`contacts:${job.entityId}:${job.id}`);
  // The first review is read when the dialog opens; a review of typed billing details replaces it on request.
  const loadFirst = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.reviewVworkJobInvoice(job.entityId, job.id, undefined, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, job.entityId, job.id, onAccessDenied],
  );
  const first = useResource(`invoice-review:${job.entityId}:${job.id}:${job.version}`, loadFirst);
  const [typed, setTyped] = useState<InvoiceReview | null>(null);
  const review: InvoiceReview | null = typed ?? first.data ?? null;
  const [term, setTerm] = useState("");
  const [contacts, setContacts] = useState<ContactOption[] | null>(null);
  const [contact, setContact] = useState<ContactOption | null>(null);
  const [currency, setCurrency] = useState("NZD");
  const [basis, setBasis] = useState("Exclusive");
  const [lines, setLines] = useState<Line[]>([emptyLine()]);

  const billing = (): Billing | undefined =>
    contact
      ? {
          contactId: contact.id,
          currency: currency.trim().toUpperCase(),
          lineAmountTypes: basis,
          lines: lines.map((line) => ({
            description: line.description.trim(),
            quantity: line.quantity.trim(),
            unitAmount: line.unitAmount.trim(),
            accountCode: line.accountCode.trim(),
            taxType: line.taxType.trim(),
          })),
        }
      : undefined;
  const complete =
    contact !== null &&
    /^[A-Za-z]{3}$/.test(currency.trim()) &&
    lines.every((line) => Object.values(line).every((value) => value.trim() !== ""));

  async function reviewTyped(next: Billing) {
    const result = await action.run(
      (signal) => api.reviewVworkJobInvoice(job.entityId, job.id, next, signal),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    if (result) setTyped(result);
  }

  async function find(event: FormEvent) {
    event.preventDefault();
    const result = await search.run(
      (signal) => api.searchXeroContacts(job.entityId, job.id, term.trim(), signal),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    if (result) setContacts(result);
  }
  async function create() {
    if (!review?.fingerprint) return;
    const result = await action.run(
      (signal) =>
        api.createVworkJobInvoice(
          job.entityId,
          job.id,
          {
            version: job.version,
            fingerprint: review.fingerprint!,
            ...(review.source === "BILLING" ? { billing: billing() } : {}),
          },
          signal,
        ),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    if (result) onDone(result.outcome as "CREATED" | "LINKED_EXISTING");
  }
  const update = (index: number, patch: Partial<Line>) =>
    setLines((current) => current.map((line, at) => (at === index ? { ...line, ...patch } : line)));
  const needsBilling =
    review?.billingRequired || (review?.source === "BILLING" && !review.fingerprint);
  const reviewed = review !== null && !review.billingRequired && review.fingerprint !== undefined;

  return (
    <Modal
      title="Create draft invoice"
      onClose={() => {
        if (!action.busy) onClose();
      }}
    >
      <p>
        {job.entityName} · {job.reference || `vWork job ${job.id}`} ·{" "}
        {job.customerName || "Customer not recorded"}
      </p>
      <p className="supporting">
        This creates a draft sales invoice in Xero for this entity. Xero is searched first, and an
        invoice that already exists is linked instead. The invoice is never approved or sent from
        here.
      </p>
      {first.status === "loading" ? <Loading label="Preparing the invoice…" /> : null}
      {first.status === "error" ? (
        <Failure error={first.error} onRetry={first.refresh} label="Retry review" />
      ) : null}
      {action.error ? <Failure error={action.error} /> : null}
      {needsBilling ? (
        <div>
          <h3>Billing details</h3>
          <p className="supporting">
            This job has no linked quote. Choose the Xero contact and enter each line. Nothing is
            filled in for you.
          </p>
          <form onSubmit={find} className="detail-form">
            <div className="field">
              <label htmlFor={`${ids}-contact`}>Find the Xero contact</label>
              <input
                id={`${ids}-contact`}
                value={term}
                onChange={(event) => setTerm(event.target.value)}
                minLength={2}
                maxLength={100}
              />
            </div>
            <Button
              variant="primary"
              type="submit"
              disabled={term.trim().length < 2 || search.busy}
            >
              {search.busy ? "Searching…" : "Search contacts"}
            </Button>
          </form>
          {search.error ? <Failure error={search.error} /> : null}
          {contacts && contacts.length === 0 ? <p>No contacts match.</p> : null}
          {contacts && contacts.length > 0 ? (
            <fieldset>
              <legend>Choose the contact</legend>
              {contacts.map((option) => (
                <label key={option.id} className="checkbox-label">
                  <input
                    type="radio"
                    name={`${ids}-pick`}
                    checked={contact?.id === option.id}
                    onChange={() => setContact(option)}
                  />{" "}
                  {option.name}
                </label>
              ))}
            </fieldset>
          ) : null}
          {contact ? (
            <p>
              Contact: <strong>{contact.name}</strong>
            </p>
          ) : null}
          <div className="field">
            <label htmlFor={`${ids}-currency`}>Currency (three letters)</label>
            <input
              id={`${ids}-currency`}
              value={currency}
              maxLength={3}
              onChange={(event) => setCurrency(event.target.value)}
            />
          </div>
          <div className="field">
            <label htmlFor={`${ids}-basis`}>Amounts are</label>
            <select
              id={`${ids}-basis`}
              value={basis}
              onChange={(event) => setBasis(event.target.value)}
            >
              <option value="Exclusive">Tax exclusive</option>
              <option value="Inclusive">Tax inclusive</option>
              <option value="NoTax">No tax</option>
            </select>
          </div>
          {lines.map((line, index) => (
            <fieldset key={index}>
              <legend>Line {index + 1}</legend>
              {(
                [
                  ["description", "Description"],
                  ["quantity", "Quantity"],
                  ["unitAmount", "Unit amount"],
                  ["accountCode", "Account code"],
                  ["taxType", "Tax type"],
                ] as const
              ).map(([key, label]) => (
                <div className="field" key={key}>
                  <label htmlFor={`${ids}-${index}-${key}`}>{label}</label>
                  <input
                    id={`${ids}-${index}-${key}`}
                    value={line[key]}
                    onChange={(event) => update(index, { [key]: event.target.value })}
                  />
                </div>
              ))}
              {lines.length > 1 ? (
                <Button
                  onClick={() => setLines((current) => current.filter((_, at) => at !== index))}
                >
                  Remove line {index + 1}
                </Button>
              ) : null}
            </fieldset>
          ))}
          <div className="dialog-actions">
            <Button
              onClick={() => setLines((current) => [...current, emptyLine()])}
              disabled={lines.length >= 100}
            >
              Add line
            </Button>
            <Button
              variant="primary"
              disabled={!complete || action.busy}
              onClick={() => {
                const next = billing();
                if (next) void reviewTyped(next);
              }}
            >
              {action.busy ? "Checking…" : "Review invoice"}
            </Button>
          </div>
        </div>
      ) : null}
      {reviewed ? (
        <>
          <dl className="detail-metadata">
            <div>
              <dt>Customer</dt>
              <dd>{review.customer}</dd>
            </div>
            {review.quoteNumber ? (
              <div>
                <dt>Quote</dt>
                <dd>{review.quoteNumber}</dd>
              </div>
            ) : null}
            <div>
              <dt>Xero reference</dt>
              <dd>{review.reference}</dd>
            </div>
            <div>
              <dt>Lines</dt>
              <dd>{review.lineCount}</dd>
            </div>
            <div>
              <dt>Total before tax</dt>
              {review.source === "BOOKING" ? (
                <dd>Not priced. Add the price, account and tax in Xero.</dd>
              ) : (
                <dd className="money">{formatMoney(review.total, review.currency)}</dd>
              )}
            </div>
          </dl>
          <div className="dialog-actions">
            <Button variant="primary" busy={action.busy} onClick={() => void create()}>
              {action.busy ? "Creating draft…" : "Create draft invoice"}
            </Button>
            <Button variant="tertiary" data-autofocus disabled={action.busy} onClick={onClose}>
              Cancel
            </Button>
          </div>
        </>
      ) : (
        <div className="dialog-actions">
          <Button variant="tertiary" data-autofocus disabled={action.busy} onClick={onClose}>
            Cancel
          </Button>
        </div>
      )}
    </Modal>
  );
}
