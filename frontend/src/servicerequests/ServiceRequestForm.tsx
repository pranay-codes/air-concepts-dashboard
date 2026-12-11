import { useCallback, useEffect, useId, useState, type FormEvent, type ReactNode } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { Entity } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { ScheduleContactPicker } from "../scheduling/ScheduleContactPicker";
import type { ScheduleContactDetails } from "../scheduling/contracts";
import { Failure, Notice } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import type { RequestDetail, RequestDraft, RequestSource } from "./contracts";
import { sourceLabels, statusLabels } from "./text";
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

export function ServiceRequestForm({
  api,
  entities,
  entityId,
  existing,
  onClose,
  onSaved,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  entities: Entity[];
  /** The entity a new request starts in. */
  entityId: string;
  existing?: RequestDetail;
  onClose(): void;
  onSaved(saved: RequestDetail): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  // Stable for the life of the form, so that a retry after a lost response cannot create a second request.
  const [id] = useState(() => existing?.summary.id ?? crypto.randomUUID());
  const [draft, setDraft] = useState<RequestDraft>(() => ({
    entityId: existing?.summary.entityId ?? entityId,
    customerName: existing?.summary.customerName ?? "",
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
  const [edited, setEdited] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => () => onDirty(false), [onDirty]);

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
  const settings = useResource(JSON.stringify(["request-settings", draft.entityId]), loadSettings);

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
    lookup.site.length >= 5 || !!lookup.contactId,
  );

  const problems: Partial<Record<keyof typeof required | "contact" | "email", string>> = {};
  for (const key of Object.keys(required) as (keyof typeof required)[])
    if (!draft[key].trim()) problems[key] = required[key];
  const { name, email, phone, mobile } = draft.contactFields;
  const reachable = [email, phone, mobile].some((value) => value.trim());
  // An older request may keep its text, but once any field is filled it needs a way to reach them.
  if (!reachable && (name.trim() || !draft.contactDetails))
    problems.contact = "Enter an email, phone or mobile number.";
  if (email.trim() && !/^[^\s<>,;@]+@[^\s<>,;@]+\.[^\s<>,;@]+$/.test(email.trim()))
    problems.email = "Enter a valid email address.";
  const errors = submitted ? problems : {};

  function changeContact(patch: Partial<RequestDraft["contactFields"]>) {
    change({ contactFields: { ...draft.contactFields, ...patch } });
  }

  function chooseContact(details: ScheduleContactDetails) {
    if (details.entityId !== draft.entityId) return;
    setContactName(details.name);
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
      siteAddress: details.streetAddress || draft.siteAddress,
    });
  }

  function close() {
    if (busy) return;
    if (edited && !window.confirm("Discard unsaved changes to this request?")) return;
    onClose();
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (busy || resolving) return;
    setSubmitted(true);
    if (Object.keys(problems).length) return;
    setBusy(true);
    setError("");
    try {
      const saved = await api.serviceRequests!.save(id, draft);
      onDirty(false);
      onSaved(saved);
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal
      title={existing ? `Edit ${existing.summary.reference}` : "New service request"}
      className="request-modal"
      onClose={close}
    >
      <form noValidate onSubmit={(event) => void save(event)}>
        {error ? (
          <p role="alert" className="request-field-error">
            {error}
          </p>
        ) : null}
        {submitted && Object.keys(problems).length ? (
          <p role="status" className="request-field-error">
            Check the highlighted fields before saving.
          </p>
        ) : null}
        <fieldset className="request-form" disabled={busy}>
          {!existing && entities.length > 1 ? (
            <Field label="Entity">
              {(props) => (
                <select
                  {...props}
                  value={draft.entityId}
                  onChange={(event) => {
                    setContactName(null);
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
                  {entities.map((entity) => (
                    <option key={entity.id} value={entity.id}>
                      {entity.displayName}
                    </option>
                  ))}
                </select>
              )}
            </Field>
          ) : null}
          <div className="request-wide">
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
                change({ xeroContactId: null });
              }}
              onAccessDenied={onAccessDenied}
              onResolving={setResolving}
            />
          </div>
          <Field label="Customer name" error={errors.customerName}>
            {(props) => (
              <input
                {...props}
                maxLength={500}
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
                value={draft.contactFields.name}
                onChange={(event) => changeContact({ name: event.target.value })}
              />
            )}
          </Field>
          <div className="request-wide request-contact">
            {draft.contactDetails ? (
              <p className="request-text">
                Saved contact details: {draft.contactDetails}
                {"\n"}Filling in the fields below replaces this text.
              </p>
            ) : null}
            <Field label="Email" error={errors.email ?? errors.contact}>
              {(props) => (
                <input
                  {...props}
                  type="email"
                  maxLength={255}
                  value={draft.contactFields.email}
                  onChange={(event) => changeContact({ email: event.target.value })}
                />
              )}
            </Field>
            <Field label="Phone">
              {(props) => (
                <input
                  {...props}
                  type="tel"
                  maxLength={50}
                  value={draft.contactFields.phone}
                  onChange={(event) => changeContact({ phone: event.target.value })}
                />
              )}
            </Field>
            <Field label="Mobile">
              {(props) => (
                <input
                  {...props}
                  type="tel"
                  maxLength={50}
                  value={draft.contactFields.mobile}
                  onChange={(event) => changeContact({ mobile: event.target.value })}
                />
              )}
            </Field>
          </div>
          <Field label="Site address" error={errors.siteAddress}>
            {(props) => (
              <textarea
                {...props}
                rows={2}
                maxLength={2000}
                value={draft.siteAddress}
                onChange={(event) => change({ siteAddress: event.target.value })}
              />
            )}
          </Field>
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
          <Field label="How it arrived">
            {(props) => (
              <select
                {...props}
                value={draft.source}
                onChange={(event) => change({ source: event.target.value as RequestSource })}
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
                <option value="">{existing ? "Unassigned" : "Default (Service Manager)"}</option>
                {existing?.summary.owner &&
                !settings.data?.staff.some((p) => p.id === existing.summary.owner?.id) ? (
                  <option value={existing.summary.owner.id}>{existing.summary.owner.name}</option>
                ) : null}
                {settings.data?.staff.map((person) => (
                  <option key={person.id} value={person.id}>
                    {person.name}
                  </option>
                ))}
              </select>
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
          <div className="request-wide">
            <Field label="Notes (optional)">
              {(props) => (
                <textarea
                  {...props}
                  rows={2}
                  maxLength={4000}
                  value={draft.notes}
                  onChange={(event) => change({ notes: event.target.value })}
                />
              )}
            </Field>
          </div>
        </fieldset>
        {settings.error ? (
          <Failure error={settings.error} onRetry={settings.refresh} label="Retry staff list" />
        ) : null}
        {duplicates.data?.length ? (
          <Notice tone="warning">
            <p>Possible duplicate. Open requests for the same customer or site:</p>
            <ul>
              {duplicates.data.map((item) => (
                <li key={item.id}>
                  {item.reference} · {item.customerName} · {item.siteAddress} (
                  {statusLabels[item.status]})
                </li>
              ))}
            </ul>
          </Notice>
        ) : null}
        <div className="action-row">
          <button type="submit" className="primary" disabled={busy || resolving}>
            {busy ? "Saving…" : existing ? "Save changes" : "Create request"}
          </button>
          <button type="button" onClick={close} disabled={busy}>
            Cancel
          </button>
        </div>
      </form>
    </Modal>
  );
}
