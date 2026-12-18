import { useCallback, useEffect, useState, type FormEvent } from "react";
import { ApiError, isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import type { CreateJobDraft, CreateJobRequest } from "./contracts";
import { SITE_ADDRESS_HINT, validSiteAddress } from "./siteAddress";
import "./create-job.css";

type Props = Omit<
  Parameters<typeof JobForm>[0],
  "selectedTemplate" | "templates" | "refreshTemplates"
>;

export function CreateJobForm(props: Props) {
  const key = `${props.profile.subject}:${props.profile.role}:${props.entity.id}:${props.itemId}`;
  return <TemplatePicker key={key} {...props} />;
}

function TemplatePicker(props: Props) {
  const { api, entity, itemId, onAccessDenied, onCancel } = props;
  const [picked, setSelected] = useState<string | null>(null);
  const [confirmed, setConfirmed] = useState(false);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.listJobTemplates(entity.id, itemId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, itemId, onAccessDenied],
  );
  const resource = useResource(
    `job-templates:${props.profile.subject}:${entity.id}:${itemId}`,
    load,
  );
  // DEF-097: the template already chosen for this quote is preselected; the person can change it.
  const preferred = resource.data?.templates.some((t) => t.id === resource.data?.preferredTemplate)
    ? (resource.data?.preferredTemplate ?? "")
    : "";
  const selected = picked ?? preferred;
  if (confirmed)
    return (
      <>
        {resource.status === "error" ? (
          <Failure error={resource.error} onRetry={resource.refresh} label="Retry templates" />
        ) : null}
        <JobForm
          {...props}
          selectedTemplate={selected}
          templates={resource.data?.templates ?? []}
          refreshTemplates={resource.refresh}
        />
      </>
    );
  return (
    <section className="create-job create-job-picker card" aria-label="Choose vWork template">
      <h2>Create vWork job</h2>
      <p>{entity.displayName}</p>
      {resource.status === "loading" ? <Loading label="Loading vWork templates…" /> : null}
      {resource.status === "error" ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry templates" />
      ) : null}
      {resource.data && resource.data.templates.length === 0 ? (
        <>
          <p>No vWork templates are available. Check the vWork connection and templates.</p>
          <button type="button" onClick={resource.refresh}>
            Retry templates
          </button>
        </>
      ) : null}
      {resource.data && resource.data.templates.length > 0 ? (
        <>
          <label>
            vWork template
            <select value={selected} onChange={(event) => setSelected(event.target.value)}>
              <option value="">Choose a template</option>
              {resource.data.templates.map((template) => (
                <option key={template.id} value={template.id}>
                  {template.name}
                </option>
              ))}
            </select>
          </label>
          <button
            type="button"
            className="primary"
            disabled={!selected}
            onClick={() => setConfirmed(true)}
          >
            Continue
          </button>
        </>
      ) : null}
      <button type="button" onClick={onCancel}>
        Back to job
      </button>
    </section>
  );
}

function JobForm({
  api,
  entity,
  itemId,
  profile,
  onDirty,
  onCancel,
  onCompleted,
  onAccessDenied,
  retryOperationId,
  selectedTemplate,
  templates,
  refreshTemplates,
}: {
  api: DashboardApi;
  entity: Entity;
  itemId: string;
  profile: Profile;
  onDirty(value: boolean): void;
  onCancel(): void;
  onCompleted(): void;
  onAccessDenied(): void;
  retryOperationId?: string;
  selectedTemplate: string;
  templates: { id: string; name: string }[];
  refreshTemplates(): void;
}) {
  const key = `${profile.subject}:${profile.role}:${entity.id}:${itemId}`;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.createJobDraft(entity.id, itemId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, itemId, onAccessDenied],
  );
  const resource = useResource(`job-draft:${key}`, load);
  return (
    <section aria-label="Create job">
      {resource.status === "loading" ? <Loading label="Preparing job details…" /> : null}
      {resource.status === "error" ? (
        <>
          <Failure error={resource.error} onRetry={resource.refresh} label="Retry job draft" />
          <button type="button" onClick={onCancel}>
            Back to job
          </button>
        </>
      ) : null}
      {resource.data ? (
        <DraftEditor
          key={key}
          api={api}
          entity={entity}
          itemId={itemId}
          draft={resource.data}
          onDirty={onDirty}
          onCancel={onCancel}
          onCompleted={onCompleted}
          onAccessDenied={onAccessDenied}
          retryOperationId={retryOperationId}
          selectedTemplate={selectedTemplate}
          templates={templates}
          refreshTemplates={refreshTemplates}
        />
      ) : null}
    </section>
  );
}

function DraftEditor({
  api,
  entity,
  itemId,
  draft,
  onDirty,
  onCancel,
  onCompleted,
  onAccessDenied,
  retryOperationId,
  selectedTemplate,
  templates,
  refreshTemplates,
}: {
  api: DashboardApi;
  entity: Entity;
  itemId: string;
  draft: CreateJobDraft;
  onDirty(value: boolean): void;
  onCancel(): void;
  onCompleted(): void;
  onAccessDenied(): void;
  retryOperationId?: string;
  selectedTemplate: string;
  templates: { id: string; name: string }[];
  refreshTemplates(): void;
}) {
  const initial = (): CreateJobRequest => ({
    version: draft.version,
    reference: draft.reference ?? "",
    templateId: selectedTemplate,
    description:
      draft.scope
        .map((line) => line.description)
        .filter(Boolean)
        .join("\n") || draft.quoteNumber,
    customer: draft.customer ?? "",
    contactPerson: draft.contactPerson ?? "",
    phone: draft.phone ?? "",
    siteAddress: draft.siteAddress ?? "",
    notes: "",
    contactDetails: draft.contactDetails,
    scope: draft.scope
      .filter((line) => line.description?.trim() && line.quantity?.trim())
      .map((line) => ({
        description: line.description ?? "",
        quantity: line.quantity ?? "",
      })),
  });
  const [original] = useState(initial);
  const [form, setForm] = useState(initial);
  const action = useAction(`create-job:${entity.id}:${itemId}`);
  const dirty = JSON.stringify(original) !== JSON.stringify(form);
  useEffect(() => {
    onDirty(dirty);
    return () => onDirty(false);
  }, [dirty, onDirty]);
  const [sameAsBilling, setSameAsBilling] = useState(false);
  const billing = form.contactDetails?.billingAddress ?? "";
  const update = (patch: Partial<CreateJobRequest>) =>
    setForm((current) => {
      const next = { ...current, ...patch };
      return sameAsBilling
        ? { ...next, siteAddress: next.contactDetails?.billingAddress ?? "" }
        : next;
    });
  const siteInvalid = !validSiteAddress(form.siteAddress);
  // The attempt is recorded as not created: retrying starts from the job.
  const lookupFailed =
    action.error instanceof ApiError &&
    [
      "VWORK_SEARCH_UNAVAILABLE",
      "VWORK_CUSTOMER_FAILED",
      "VWORK_ASSET_FAILED",
      "VWORK_ASSET_DISABLED",
    ].includes(action.error.code);
  const unknown =
    action.error instanceof ApiError &&
    (action.error.code === "EXTERNAL_OUTCOME_UNKNOWN" ||
      action.error.code === "NETWORK_ERROR" ||
      action.error.code === "REQUEST_TIMEOUT" ||
      action.error.code === "INVALID_RESPONSE" ||
      (action.error.status >= 500 &&
        !lookupFailed &&
        action.error.code !== "VWORK_TEMPLATES_UNAVAILABLE"));
  const valid =
    [
      form.reference,
      form.templateId,
      form.description,
      form.customer,
      form.contactPerson,
      form.phone,
      form.siteAddress,
    ].every((value) => value.trim().length > 0) &&
    !siteInvalid &&
    form.scope.every((line) => line.description.trim() && line.quantity.trim());
  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!valid || unknown || lookupFailed) return;
    const result = await action.run(
      (signal) =>
        retryOperationId
          ? api.retryVworkOperation(entity.id, itemId, retryOperationId, form, signal)
          : api.createVworkJob(entity.id, itemId, form, signal),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    if (result) {
      onDirty(false);
      onCompleted();
    }
  }
  const textField = (
    label: string,
    field: "reference" | "description" | "customer" | "contactPerson" | "phone" | "siteAddress",
  ) => (
    <label>
      {label}
      <input
        type={field === "phone" ? "tel" : "text"}
        value={form[field]}
        required
        readOnly={field === "customer"}
        maxLength={
          field === "reference"
            ? 255
            : field === "phone"
              ? 40
              : field === "siteAddress"
                ? 2000
                : field === "description"
                  ? 4000
                  : 500
        }
        onChange={(event) => update({ [field]: event.target.value })}
      />
    </label>
  );
  return (
    <div className="create-job">
      <header className="create-job-heading">
        <h2>{retryOperationId ? "Retry vWork job" : "Create vWork job"}</h2>
        <p className="supporting">
          {entity.displayName} · Quote {draft.quoteNumber}
        </p>
      </header>
      {unknown ? (
        <div className="notice error">
          <p role="alert">
            vWork could not confirm the job. The job may have been created. Return to the job and
            check its status before trying again.
          </p>
        </div>
      ) : action.error ? (
        <Failure error={action.error} />
      ) : null}
      <form onSubmit={submit}>
        <fieldset className="card create-job-section">
          <legend>Job details</legend>
          <div className="create-job-template">
            <label>
              vWork template
              <select
                value={form.templateId}
                onChange={(event) => update({ templateId: event.target.value })}
              >
                {!templates.some((template) => template.id === form.templateId) ? (
                  <option value={form.templateId}>Previously selected template</option>
                ) : null}
                {templates.map((template) => (
                  <option key={template.id} value={template.id}>
                    {template.name}
                  </option>
                ))}
              </select>
            </label>
            <button type="button" onClick={refreshTemplates}>
              Refresh templates
            </button>
          </div>
          {textField("Job description", "description")}
          <label>
            Site address
            <input
              type="text"
              value={form.siteAddress}
              required
              readOnly={sameAsBilling}
              maxLength={2000}
              aria-invalid={siteInvalid || undefined}
              aria-describedby="create-job-site-help"
              onChange={(event) => update({ siteAddress: event.target.value })}
            />
          </label>
          <label className="checkbox-label">
            <input
              type="checkbox"
              checked={sameAsBilling}
              disabled={!sameAsBilling && !validSiteAddress(billing)}
              onChange={(event) => {
                setSameAsBilling(event.target.checked);
                if (event.target.checked)
                  setForm((current) => ({ ...current, siteAddress: billing }));
              }}
            />
            Site address is the same as billing address
          </label>
          <p id="create-job-site-help" className="supporting">
            {siteInvalid
              ? SITE_ADDRESS_HINT
              : "Used for the vWork asset and the En Route, Arrived on Site and Completed Job steps."}
          </p>
        </fieldset>
        <fieldset className="card create-job-section">
          <legend>Customer &amp; contact</legend>
          <p className="supporting">
            Copied from Xero. Review the details before creating the job.
          </p>
          <div className="create-job-grid">
            {textField("Customer", "customer")}
            {textField("Contact person", "contactPerson")}
            {textField("Phone", "phone")}
            <label>
              Email address
              <input
                type="email"
                value={form.contactDetails?.email ?? ""}
                maxLength={1000}
                onChange={(event) =>
                  update({ contactDetails: { ...form.contactDetails, email: event.target.value } })
                }
              />
            </label>
          </div>
          <details className="create-job-extra">
            <summary>More contact details</summary>
            <div className="create-job-grid">
              <label>
                Mobile
                <input
                  type="tel"
                  value={form.contactDetails?.mobile ?? ""}
                  maxLength={40}
                  onChange={(event) =>
                    update({
                      contactDetails: { ...form.contactDetails, mobile: event.target.value },
                    })
                  }
                />
              </label>
            </div>
            <label>
              Billing address
              <input
                type="text"
                value={form.contactDetails?.billingAddress ?? ""}
                maxLength={2000}
                onChange={(event) =>
                  update({
                    contactDetails: { ...form.contactDetails, billingAddress: event.target.value },
                  })
                }
              />
            </label>
            <label>
              Additional Xero contact details
              <textarea
                rows={4}
                value={form.contactDetails?.additionalDetails ?? ""}
                maxLength={5000}
                onChange={(event) =>
                  update({
                    contactDetails: {
                      ...form.contactDetails,
                      additionalDetails: event.target.value,
                    },
                  })
                }
              />
            </label>
          </details>
          <p className="supporting">
            Contact details are saved to the vWork customer before the job is created. A copy is
            included in the job notes.
          </p>
        </fieldset>
        <div className="action-row">
          <button type="button" onClick={onCancel}>
            Back to job
          </button>
          <button
            type="submit"
            className="primary"
            disabled={!valid || action.busy || unknown || lookupFailed}
          >
            {action.busy ? "Creating job…" : retryOperationId ? "Retry job" : "Create job"}
          </button>
        </div>
      </form>
    </div>
  );
}
