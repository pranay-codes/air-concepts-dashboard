import {
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { Entity } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { ScheduleContactPicker } from "../scheduling/ScheduleContactPicker";
import type { ScheduleContactDetails } from "../scheduling/contracts";
import { Failure, Notice } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import type { ContactResult, RequestDetail, RequestDraft, RequestSource } from "./contracts";
import { ContactMatchDialog, type ContactChoice } from "./ContactMatchDialog";
import { sourceLabels, statusLabels } from "./text";
import { SITE_ADDRESS_HINT, validSiteAddress } from "../workitems/siteAddress";
import "../scheduling/scheduleForm.css";
import "./serviceRequests.css";

function Field({
  label,
  error,
  children,
}: {
  label: string;
  error?: string;
  children(props: {
    id: string;
    "aria-invalid": true | undefined;
    "aria-describedby": string | undefined;
  }): ReactNode;
}) {
  const id = useId();
  return (
    <div className="request-field">
      <label htmlFor={id}>{label}</label>
      {children({
        id,
        "aria-invalid": error ? true : undefined,
        "aria-describedby": error ? `${id}-error` : undefined,
      })}
      {error ? (
        <p id={`${id}-error`} className="request-field-error">
          {error}
        </p>
      ) : null}
    </div>
  );
}

const noContact = { name: "", email: "", phone: "", mobile: "" };

const required = {
  customerName: "Enter the customer name.",
  siteAddress: "Enter the site address.",
  issueDescription: "Describe the reported issue.",
} as const;

const contactMessages: Record<ContactResult["outcome"], string> = {
  CREATED: "Customer created in Xero and linked.",
  LINKED_EXISTING: "Linked to the existing Xero contact.",
  MATCHES_FOUND:
    "A Xero contact with this name already exists with different details. Use Create in Xero on the request to choose one.",
  UNAVAILABLE:
    "The Xero contact could not be checked or created. Use Create in Xero on the request to try again.",
};

export function ServiceRequestForm({
  api,
  entities,
  entityId,
  existing,
  onClose,
  returnFocusTo,
  onSaved,
  onDirty,
  onAccessDenied,
  onOpenRequest,
  quoteSource,
}: {
  api: DashboardApi;
  entities: Entity[];
  /** The entity a new request starts in, or "" when the user has to choose one. */
  entityId: string;
  existing?: RequestDetail;
  onClose(): void;
  returnFocusTo?(): HTMLElement | null;
  /** `note` says what happened to the customer's Xero contact, when the request was created. */
  onSaved(saved: RequestDetail, note?: string): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
  /** Opens a possible duplicate in place of this form. */
  onOpenRequest?(id: string, entityId: string): void;
  quoteSource?: { id: string; customerName: string };
}) {
  const ids = useId();
  // Stable for the life of the form, so that a retry after a lost response cannot create a second request.
  const [id] = useState(() => existing?.summary.id ?? crypto.randomUUID());
  const [draft, setDraft] = useState<RequestDraft>(() => ({
    entityId: existing?.summary.entityId ?? entityId,
    customerName: existing?.summary.customerName ?? quoteSource?.customerName ?? "",
    contactDetails:
      existing && !Object.values(existing.contactFields).some(Boolean)
        ? existing.contactDetails
        : "",
    contactFields: existing?.contactFields ?? noContact,
    siteAddress: existing?.summary.siteAddress ?? "",
    issueDescription: existing?.summary.issueDescription ?? "",
    notes: existing?.notes ?? "",
    source: existing?.source ?? "PHONE",
    equipmentNote: existing?.equipmentNote ?? "",
    preferredDate: existing?.preferredDate ?? null,
    ownerId: existing?.summary.owner?.id ?? null,
    xeroContactId: existing?.contact?.id ?? null,
    version: existing?.summary.version ?? -1,
  }));
  const [contactName, setContactName] = useState(existing?.contact?.name ?? null);
  const [resolving, setResolving] = useState(false);
  const [sameAsBilling, setSameAsBilling] = useState(false);
  /** The linked contact's billing address, once read from Xero. */
  const [billing, setBilling] = useState<{ contactId: string; address: string } | null>(null);
  const [billingError, setBillingError] = useState("");
  /** The billing address typed for a customer that has no Xero contact yet; sent only when the contact is created. */
  const [billingAddress, setBillingAddress] = useState("");
  const [edited, setEdited] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  /** SR-CONTACT-01: existing Xero contacts found for the customer, waiting for the user's choice. */
  const [found, setFound] = useState<ContactChoice[] | null>(null);
  const [foundError, setFoundError] = useState("");
  const matchesChecked = useRef(false);
  const [emailLeft, setEmailLeft] = useState(false);
  const [invalidAttempt, setInvalidAttempt] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const form = useRef<HTMLFormElement>(null);
  const [createdRequest, setCreatedRequest] = useState<RequestDetail | null>(null);
  const errorMessage = useRef<HTMLParagraphElement>(null);
  useEffect(() => () => onDirty(false), [onDirty]);
  // Start at the first thing to ask: the entity if unknown, else the contact search.
  useEffect(() => {
    form.current?.querySelector<HTMLElement>("[data-first-field], [role=combobox]")?.focus();
  }, []);
  useEffect(() => {
    if (invalidAttempt) form.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  }, [invalidAttempt]);
  useEffect(() => {
    if (error) errorMessage.current?.focus();
  }, [error]);
  useEffect(() => {
    if (!edited) return;
    const warn = (event: Event) => event.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [edited]);

  function change(patch: Partial<RequestDraft>) {
    setDraft((current) => ({ ...current, ...patch }));
    setEdited(true);
    onDirty(true);
    setError("");
  }

  const loadSettings = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.settings(draft.entityId, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, draft.entityId, onAccessDenied],
  );
  const settings = useResource(
    JSON.stringify(["request-settings", draft.entityId]),
    loadSettings,
    !!draft.entityId,
  );
  const manager = settings.data?.staff.find((p) => p.id === settings.data?.serviceManagerId);
  const defaultOwner = manager
    ? `Default: ${manager.name} (Service Manager)`
    : settings.data && !settings.data.serviceManagerId
      ? "Default: unassigned (no Service Manager set)"
      : "Default (Service Manager)";

  const [lookup, setLookup] = useState({ site: "", contactId: null as string | null });
  useEffect(() => {
    const timer = setTimeout(
      () => setLookup({ site: draft.siteAddress.trim(), contactId: draft.xeroContactId }),
      400,
    );
    return () => clearTimeout(timer);
  }, [draft.siteAddress, draft.xeroContactId]);
  const loadDuplicates = useCallback(
    (signal: AbortSignal) =>
      api.serviceRequests!.duplicates(
        {
          entityId: draft.entityId,
          siteAddress: lookup.site,
          contactId: lookup.contactId,
          excludeId: id,
        },
        signal,
      ),
    [api, draft.entityId, lookup, id],
  );
  const duplicates = useResource(
    JSON.stringify(["request-duplicates", draft.entityId, lookup]),
    loadDuplicates,
    !!draft.entityId && (lookup.site.length >= 5 || !!lookup.contactId),
  );

  const problems: Partial<
    Record<keyof typeof required | "entity" | "contact" | "email" | "billing", string>
  > = {};
  if (!draft.entityId) problems.entity = "Choose the entity for this request.";
  for (const key of Object.keys(required) as (keyof typeof required)[])
    if (!draft[key].trim()) problems[key] = required[key];
  if (draft.siteAddress.trim() && !validSiteAddress(draft.siteAddress))
    problems.siteAddress = SITE_ADDRESS_HINT;
  const billingText = billingAddress.trim();
  const billingProblem =
    !draft.xeroContactId && billingText && billingText.length < 5
      ? "Enter a complete billing address."
      : "";
  if (billingProblem) problems.billing = billingProblem;
  const { name, email, phone, mobile } = draft.contactFields;
  const reachable = [email, phone, mobile].some((value) => value.trim());
  // An older request may keep its text, but once any field is filled it needs a way to reach them.
  if (!reachable && (name.trim() || !draft.contactDetails))
    problems.contact = "Enter an email, phone or mobile number.";
  if (email.trim() && !/^[^\s<>,;@]+@[^\s<>,;@]+\.[^\s<>,;@]+$/.test(email.trim()))
    problems.email = "Enter a valid email address.";
  // Everything is reported on save; a mistyped email also as soon as the field is left.
  const errors: typeof problems = submitted
    ? problems
    : { email: emailLeft ? problems.email : undefined };
  const reachError = errors.contact
    ? ({ "aria-invalid": true, "aria-describedby": `${ids}-reach-error` } as const)
    : {};

  function changeContact(patch: Partial<RequestDraft["contactFields"]>) {
    change({ contactFields: { ...draft.contactFields, ...patch } });
  }

  function chooseContact(details: ScheduleContactDetails) {
    if (details.entityId !== draft.entityId) return;
    setContactName(details.name);
    setBilling({ contactId: details.id, address: details.postalAddress });
    setBillingError("");
    const copyBilling = sameAsBilling && validSiteAddress(details.postalAddress);
    if (!copyBilling) setSameAsBilling(false);
    change({
      xeroContactId: details.id,
      customerName: details.name,
      contactDetails: "",
      contactFields: {
        name: details.contactName,
        email: details.email,
        phone: details.phone,
        mobile: details.mobile,
      },
      siteAddress: copyBilling ? details.postalAddress : details.streetAddress || draft.siteAddress,
    });
  }

  const noBilling =
    "This billing address cannot be a site address. Enter the physical site address.";

  async function toggleSameAsBilling(checked: boolean) {
    setBillingError("");
    const contactId = draft.xeroContactId;
    if (!checked) {
      setSameAsBilling(false);
      return;
    }
    if (!contactId) {
      // A new customer: the site address typed above is the one to copy into billing.
      if (draft.siteAddress.trim().length < 5) {
        setBillingError("Enter the site address first.");
      } else {
        setSameAsBilling(true);
        setBillingAddress(draft.siteAddress);
      }
      return;
    }
    let address = billing?.contactId === contactId ? billing.address : null;
    if (address === null) {
      setResolving(true);
      try {
        const details = await api.resolveScheduleContact(draft.entityId, contactId);
        address = details.postalAddress;
        setBilling({ contactId, address });
      } catch (failure) {
        if (isAccessFailure(failure)) onAccessDenied();
        setBillingError(apiMessage(failure));
        return;
      } finally {
        setResolving(false);
      }
    }
    if (!validSiteAddress(address)) {
      setBillingError(noBilling);
      return;
    }
    setSameAsBilling(true);
    change({ siteAddress: address });
  }

  const mayDiscard = () => !edited || window.confirm("Discard unsaved changes to this request?");

  function close() {
    if (!busy && mayDiscard()) onClose();
  }

  function openOther(other: string) {
    if (busy || !mayDiscard()) return;
    onDirty(false);
    onOpenRequest?.(other, draft.entityId);
  }

  const contactNote = useRef("");
  async function resolveContact(requestId: string, billing?: string) {
    try {
      return contactMessages[
        (await api.serviceRequests!.resolveContact(requestId, billing)).outcome
      ];
    } catch (failure) {
      // A user who may not create Xero contacts simply has nothing to report.
      return isAccessFailure(failure) ? "" : contactMessages.UNAVAILABLE;
    }
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (busy || resolving) return;
    setSubmitted(true);
    if (Object.keys(problems).length) {
      setInvalidAttempt((attempt) => attempt + 1);
      return;
    }
    if (!existing && !createdRequest && !draft.xeroContactId && !matchesChecked.current) {
      setBusy(true);
      setError("");
      const entity = draft.entityId;
      const name = draft.customerName.trim();
      let matches: ContactChoice[] = [];
      try {
        if (name.length >= 2) matches = await api.searchScheduleContacts(entity, name);
      } catch (failure) {
        // A failed check never blocks the request; the contact is resolved after it is created.
        if (isAccessFailure(failure)) onAccessDenied();
      }
      setBusy(false);
      if (matches.length) {
        setFoundError("");
        setFound(matches);
        return;
      }
      matchesChecked.current = true;
    }
    await persist(draft);
  }

  async function linkFound(contact: ContactChoice) {
    const entity = draft.entityId;
    setBusy(true);
    setFoundError("");
    try {
      // Resolving first records the contact against this entity's current Xero connection.
      const details = await api.resolveScheduleContact(entity, contact.id);
      if (details.entityId !== entity) throw new Error("The contact belongs to another entity.");
      const linked = { ...draft, xeroContactId: contact.id };
      setContactName(contact.name);
      setBilling({ contactId: contact.id, address: details.postalAddress });
      setDraft(linked);
      setFound(null);
      matchesChecked.current = true;
      setBusy(false);
      await persist(linked);
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setFoundError(apiMessage(failure));
      setBusy(false);
    }
  }

  function createFound() {
    setFound(null);
    matchesChecked.current = true;
    void persist(draft);
  }

  async function persist(toSave: RequestDraft) {
    setBusy(true);
    setError("");
    let requestCreated = createdRequest;
    try {
      const saved = createdRequest ?? (await api.serviceRequests!.save(id, toSave));
      // DEF-095: the request exists now, so a Xero problem is reported but never fails the save.
      if (!existing && !contactNote.current && !saved.contact && !toSave.xeroContactId)
        contactNote.current = await resolveContact(id, billingText || undefined);
      if (quoteSource) {
        requestCreated = saved;
        setCreatedRequest(saved);
        const link = await api.serviceRequests!.recordLink(
          saved.summary.entityId,
          "QUOTE",
          quoteSource.id,
        );
        if (link.requestId !== saved.summary.id) {
          const latest = await api.serviceRequests!.get(saved.summary.id);
          await api.serviceRequests!.link(
            latest.summary.id,
            latest.summary.version,
            "QUOTE",
            quoteSource.id,
          );
        }
      }
      onDirty(false);
      onSaved(saved, contactNote.current || undefined);
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(
        requestCreated
          ? `The service request was created, but the quote could not be linked. Retry linking or link it from the request. ${apiMessage(failure)}`
          : apiMessage(failure),
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal
      title={existing ? `Edit ${existing.summary.reference}` : "New service request"}
      className="schedule-modal request-drawer"
      onClose={close}
      returnFocusTo={returnFocusTo}
    >
      <section className="schedule-editor" aria-label="Request fields">
        <button
          type="button"
          className="schedule-close"
          aria-label="Close request form"
          onClick={close}
          disabled={busy}
        >
          ×
        </button>
        <form ref={form} noValidate onSubmit={(event) => void save(event)}>
          <div className="schedule-body">
            <p className="supporting">Fields are required unless marked optional.</p>
            {error ? (
              <p role="alert" className="notice error" ref={errorMessage} tabIndex={-1}>
                {error}
              </p>
            ) : null}
            {submitted && Object.keys(problems).length ? (
              <p role="status" className="request-field-error">
                Check the highlighted fields before saving.
              </p>
            ) : null}
            <fieldset className="schedule-form-fields" disabled={busy || !!createdRequest}>
              <section aria-labelledby={`${ids}-customer`}>
                <h3 id={`${ids}-customer`}>Customer</h3>
                {!existing && entities.length > 1 ? (
                  <Field label="Entity" error={errors.entity}>
                    {(props) => (
                      <select
                        {...props}
                        data-first-field={entityId ? undefined : true}
                        value={draft.entityId}
                        onChange={(event) => {
                          setContactName(null);
                          setSameAsBilling(false);
                          change({
                            entityId: event.target.value,
                            ownerId: null,
                            ...(draft.xeroContactId
                              ? {
                                  xeroContactId: null,
                                  customerName: "",
                                  contactDetails: "",
                                  contactFields: noContact,
                                }
                              : {}),
                          });
                        }}
                      >
                        {entityId ? null : (
                          <option value="" disabled>
                            Choose an entity
                          </option>
                        )}
                        {entities.map((entity) => (
                          <option key={entity.id} value={entity.id}>
                            {entity.displayName}
                          </option>
                        ))}
                      </select>
                    )}
                  </Field>
                ) : null}
                {draft.entityId ? (
                  <ScheduleContactPicker
                    key={draft.entityId}
                    api={api}
                    entityId={draft.entityId}
                    selected={
                      draft.xeroContactId
                        ? { id: draft.xeroContactId, name: contactName ?? "Linked contact" }
                        : null
                    }
                    onChoose={chooseContact}
                    onUnlink={() => {
                      setContactName(null);
                      setSameAsBilling(false);
                      change({ xeroContactId: null });
                    }}
                    onAccessDenied={onAccessDenied}
                    onResolving={setResolving}
                  />
                ) : (
                  <p className="supporting">Choose an entity to search its Xero contacts.</p>
                )}
                <div className="schedule-fields">
                  <Field label="Customer name" error={errors.customerName}>
                    {(props) => (
                      <input
                        {...props}
                        maxLength={500}
                        autoComplete="off"
                        value={draft.customerName}
                        onChange={(event) => change({ customerName: event.target.value })}
                      />
                    )}
                  </Field>
                  <Field label="Contact name (optional)">
                    {(props) => (
                      <input
                        {...props}
                        maxLength={255}
                        autoComplete="off"
                        value={draft.contactFields.name}
                        onChange={(event) => changeContact({ name: event.target.value })}
                      />
                    )}
                  </Field>
                </div>
                <fieldset className="request-reach" aria-describedby={`${ids}-reach`}>
                  <legend>Contact details</legend>
                  <p id={`${ids}-reach`} className="supporting">
                    Enter at least one of mobile, phone or email.
                  </p>
                  {draft.contactDetails ? (
                    <p className="request-text">
                      Saved contact details: {draft.contactDetails}
                      {"\n"}Filling in the fields below replaces this text.
                    </p>
                  ) : null}
                  <div className="request-reach-fields">
                    <Field label="Mobile">
                      {(props) => (
                        <input
                          {...props}
                          {...reachError}
                          type="tel"
                          maxLength={50}
                          autoComplete="off"
                          value={draft.contactFields.mobile}
                          onChange={(event) => changeContact({ mobile: event.target.value })}
                        />
                      )}
                    </Field>
                    <Field label="Phone">
                      {(props) => (
                        <input
                          {...props}
                          {...reachError}
                          type="tel"
                          maxLength={50}
                          autoComplete="off"
                          value={draft.contactFields.phone}
                          onChange={(event) => changeContact({ phone: event.target.value })}
                        />
                      )}
                    </Field>
                    <Field label="Email" error={errors.email}>
                      {(props) => (
                        <input
                          {...props}
                          {...reachError}
                          type="email"
                          maxLength={255}
                          autoComplete="off"
                          value={draft.contactFields.email}
                          onChange={(event) => changeContact({ email: event.target.value })}
                          onBlur={() => setEmailLeft(true)}
                        />
                      )}
                    </Field>
                  </div>
                  {errors.contact ? (
                    <p id={`${ids}-reach-error`} className="request-field-error">
                      {errors.contact}
                    </p>
                  ) : null}
                </fieldset>
              </section>

              <section aria-labelledby={`${ids}-job`}>
                <h3 id={`${ids}-job`}>Site and issue</h3>
                <Field label="Site address" error={errors.siteAddress}>
                  {(props) => (
                    <textarea
                      {...props}
                      rows={2}
                      maxLength={2000}
                      value={draft.siteAddress}
                      readOnly={sameAsBilling && !!draft.xeroContactId}
                      onChange={(event) => {
                        change({ siteAddress: event.target.value });
                        // A new customer's billing address follows the site address while the box is ticked.
                        if (sameAsBilling && !draft.xeroContactId)
                          setBillingAddress(event.target.value);
                      }}
                    />
                  )}
                </Field>
                <label className="checkbox-label">
                  <input
                    type="checkbox"
                    checked={sameAsBilling}
                    disabled={resolving}
                    onChange={(event) => void toggleSameAsBilling(event.target.checked)}
                  />
                  Site address is the same as billing address
                </label>
                {!draft.xeroContactId ? (
                  <Field label="Billing address (optional)" error={errors.billing}>
                    {(props) => (
                      <textarea
                        {...props}
                        rows={2}
                        maxLength={2000}
                        value={billingAddress}
                        readOnly={sameAsBilling}
                        onChange={(event) => {
                          setBillingAddress(event.target.value);
                          setBillingError("");
                        }}
                      />
                    )}
                  </Field>
                ) : null}
                {billingError ? <p role="alert">{billingError}</p> : null}
                {duplicates.data?.length ? (
                  <Notice tone="warning">
                    <p>Possible duplicate. Open requests for the same customer or site:</p>
                    <ul className="request-duplicates">
                      {duplicates.data.map((item) => (
                        <li key={item.id}>
                          {onOpenRequest ? (
                            <button
                              type="button"
                              className="text-button"
                              aria-label={`Open ${item.reference}`}
                              onClick={() => openOther(item.id)}
                            >
                              {item.reference}
                            </button>
                          ) : (
                            <span>{item.reference}</span>
                          )}{" "}
                          · {item.customerName} · {item.siteAddress} ({statusLabels[item.status]})
                        </li>
                      ))}
                    </ul>
                  </Notice>
                ) : null}
                <Field label="Reported issue" error={errors.issueDescription}>
                  {(props) => (
                    <textarea
                      {...props}
                      rows={3}
                      maxLength={4000}
                      value={draft.issueDescription}
                      onChange={(event) => change({ issueDescription: event.target.value })}
                    />
                  )}
                </Field>
                <div className="schedule-fields">
                  <Field label="Equipment (optional)">
                    {(props) => (
                      <input
                        {...props}
                        maxLength={500}
                        value={draft.equipmentNote}
                        onChange={(event) => change({ equipmentNote: event.target.value })}
                      />
                    )}
                  </Field>
                  <Field label="Preferred visit date (optional)">
                    {(props) => (
                      <input
                        {...props}
                        type="date"
                        value={draft.preferredDate ?? ""}
                        onChange={(event) => change({ preferredDate: event.target.value || null })}
                      />
                    )}
                  </Field>
                </div>
              </section>

              <section aria-labelledby={`${ids}-handling`}>
                <h3 id={`${ids}-handling`}>Handling</h3>
                <div className="schedule-fields">
                  <Field label="How it arrived">
                    {(props) => (
                      <select
                        {...props}
                        value={draft.source}
                        onChange={(event) =>
                          change({ source: event.target.value as RequestSource })
                        }
                      >
                        {Object.entries(sourceLabels).map(([value, label]) => (
                          <option key={value} value={value}>
                            {label}
                          </option>
                        ))}
                      </select>
                    )}
                  </Field>
                  <Field label="Owner">
                    {(props) => (
                      <select
                        {...props}
                        value={draft.ownerId ?? ""}
                        onChange={(event) => change({ ownerId: event.target.value || null })}
                      >
                        <option value="">{existing ? "Unassigned" : defaultOwner}</option>
                        {existing?.summary.owner &&
                        !settings.data?.staff.some((p) => p.id === existing.summary.owner?.id) ? (
                          <option value={existing.summary.owner.id}>
                            {existing.summary.owner.name}
                          </option>
                        ) : null}
                        {settings.data?.staff.map((person) => (
                          <option key={person.id} value={person.id}>
                            {person.name}
                          </option>
                        ))}
                      </select>
                    )}
                  </Field>
                </div>
                {settings.error ? (
                  <Failure
                    error={settings.error}
                    onRetry={settings.refresh}
                    label="Retry staff list"
                  />
                ) : null}
                <details className="schedule-more-fields" open={!!existing?.notes}>
                  <summary>Add notes</summary>
                  <Field label="Notes (optional)">
                    {(props) => (
                      <textarea
                        {...props}
                        rows={3}
                        maxLength={4000}
                        value={draft.notes}
                        onChange={(event) => change({ notes: event.target.value })}
                      />
                    )}
                  </Field>
                </details>
              </section>
            </fieldset>
          </div>
          <div className="schedule-footer">
            <div className="schedule-footer-actions">
              <button type="submit" className="primary" disabled={busy || resolving}>
                {busy
                  ? "Saving…"
                  : createdRequest
                    ? "Retry linking quote"
                    : existing
                      ? "Save changes"
                      : "Create request"}
              </button>
              <button type="button" onClick={close} disabled={busy}>
                Cancel
              </button>
            </div>
          </div>
        </form>
      </section>
      {found ? (
        <ContactMatchDialog
          customerName={draft.customerName}
          entityName={entities.find((e) => e.id === draft.entityId)?.displayName ?? "This entity"}
          matches={found}
          busy={busy}
          error={foundError}
          onUse={(contact) => void linkFound(contact)}
          onCreate={createFound}
          onCancel={() => setFound(null)}
        />
      ) : null}
    </Modal>
  );
}
