import { Button } from "../ui/Action";
import { useCallback, useState, type FormEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, EntityVworkTemplate, Profile, VworkJobTypeTemplates } from "../api/contracts";
import { isVworkTemplateRef } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { Announce } from "../ui/toast/Toaster";

interface Props {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}

export function VworkTemplatesSection(props: Props) {
  const { api, entity, profile, onAccessDenied } = props;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.entityVworkTemplates(entity.id, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, onAccessDenied],
  );
  const resource = useResource(`vwork-templates:${profile.subject}:${entity.id}`, load);
  return (
    <>
      {resource.status === "loading" ? (
        <Loading label={`Loading ${entity.displayName} vWork templates…`} />
      ) : null}
      {resource.status === "error" ? (
        <Failure error={resource.error} onRetry={resource.refresh} />
      ) : null}
      {resource.data ? <Templates {...props} initial={resource.data} /> : null}
    </>
  );
}

function Templates({ initial, onDirty, ...props }: Props & { initial: EntityVworkTemplate[] }) {
  const [assigned, setAssigned] = useState(initial.map((item) => item.templateRef));
  // Two forms share the section's one unsaved-changes flag.
  const [templatesDirty, setTemplatesDirty] = useState(false);
  const [typesDirty, setTypesDirty] = useState(false);
  return (
    <>
      <TemplatesForm
        {...props}
        initial={initial}
        onDirty={(value) => {
          setTemplatesDirty(value);
          onDirty(value || typesDirty);
        }}
        onSaved={setAssigned}
      />
      <JobTypeTemplates
        {...props}
        assigned={assigned}
        onDirty={(value) => {
          setTypesDirty(value);
          onDirty(value || templatesDirty);
        }}
      />
    </>
  );
}

/** FR-01: the template for each job type that is booked without a quote. Nothing is assumed when none is chosen. */
function JobTypeTemplates(props: Props & { assigned: string[] }) {
  const { api, entity, profile, onAccessDenied } = props;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.vworkJobTypeTemplates(entity.id, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, onAccessDenied],
  );
  const resource = useResource(`vwork-job-type-templates:${profile.subject}:${entity.id}`, load);
  if (resource.data) return <JobTypeTemplatesForm {...props} initial={resource.data} />;
  return resource.error ? (
    <Failure error={resource.error} onRetry={resource.refresh} />
  ) : (
    <Loading label={`Loading ${entity.displayName} job type templates…`} />
  );
}

function JobTypeTemplatesForm({
  api,
  entity,
  profile,
  onDirty,
  onAccessDenied,
  assigned,
  initial,
}: Props & { assigned: string[]; initial: VworkJobTypeTemplates }) {
  const [breakdown, setBreakdown] = useState(initial.breakdownTemplateRef ?? "");
  const [maintenance, setMaintenance] = useState(initial.maintenanceTemplateRef ?? "");
  const [saved, setSaved] = useState(false);
  const action = useAction(`vwork-job-type-templates-save:${profile.subject}:${entity.id}`);
  const prefix = `vwork-job-type-templates-${entity.id}`;
  // A template removed from the entity above is no longer a valid choice.
  const current = (ref: string) => (assigned.includes(ref) ? ref : "");
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const body = {
      ...(current(breakdown) ? { breakdownTemplateRef: breakdown } : {}),
      ...(current(maintenance) ? { maintenanceTemplateRef: maintenance } : {}),
    };
    const result = await action.run(
      (signal) => api.saveVworkJobTypeTemplates(entity.id, body, signal),
      (failure) => {
        if (isAccessFailure(failure)) onAccessDenied();
      },
    );
    if (result) {
      setSaved(true);
      onDirty(false);
    }
  }
  const choice = (label: string, id: string, value: string, set: (ref: string) => void) => (
    <>
      <label htmlFor={`${prefix}-${id}`}>{label}</label>
      <select
        id={`${prefix}-${id}`}
        value={current(value)}
        disabled={action.busy}
        onChange={(event) => {
          set(event.target.value);
          setSaved(false);
          onDirty(true);
        }}
      >
        <option value="">Not chosen</option>
        {assigned.map((ref) => (
          <option key={ref} value={ref}>
            {ref}
          </option>
        ))}
      </select>
    </>
  );
  return (
    <form
      className="card settings-form"
      aria-label={`Job type templates for ${entity.displayName}`}
      onSubmit={(event) => void submit(event)}
    >
      <h3>{entity.displayName} breakdown and maintenance templates</h3>
      <p>
        Booking this work creates its vWork job from the template chosen here. Without one, the
        booking is saved but its vWork job is not created. Save template references above first.
      </p>
      {choice("Breakdown template", "breakdown", breakdown, setBreakdown)}
      {choice("Maintenance template", "maintenance", maintenance, setMaintenance)}
      {action.error ? <Failure error={action.error} /> : null}
      {saved ? <Announce message="Job type templates saved." /> : null}
      <Button variant="primary" type="submit" busy={action.busy}>
        {action.busy ? "Saving…" : "Save job type templates"}
      </Button>
    </form>
  );
}

function TemplatesForm({
  api,
  entity,
  profile,
  onDirty,
  onAccessDenied,
  initial,
  onSaved,
}: Props & { initial: EntityVworkTemplate[]; onSaved(refs: string[]): void }) {
  const [lines, setLines] = useState(initial.map((item) => item.templateRef).join("\n"));
  const [selected, setSelected] = useState(
    initial.find((item) => item.isDefault)?.templateRef ?? "",
  );
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const action = useAction(`vwork-templates-save:${profile.subject}:${entity.id}`);
  const refs = lines
    .split(/\r?\n/)
    .map((value) => value.trim())
    .filter(Boolean);
  const options = [...new Set(refs)];
  const prefix = `vwork-templates-${entity.id}`;
  function changed() {
    setSaved(false);
    setError("");
    onDirty(true);
  }
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (
      refs.length < 1 ||
      refs.length > 20 ||
      refs.some((ref) => !isVworkTemplateRef(ref)) ||
      options.length !== refs.length
    ) {
      setError("Enter 1 to 20 unique template references, each at most 120 characters.");
      document.getElementById(`${prefix}-refs`)?.focus();
      return;
    }
    if (!selected || !refs.includes(selected)) {
      setError("Choose a default template.");
      document.getElementById(`${prefix}-default`)?.focus();
      return;
    }
    if (
      !window.confirm(
        `Save ${refs.length} vWork template${refs.length === 1 ? "" : "s"} for ${entity.displayName}? Default: ${selected}.`,
      )
    )
      return;
    const templates = refs.map((templateRef) => ({
      templateRef,
      isDefault: templateRef === selected,
    }));
    const result = await action.run(
      (signal) => api.saveEntityVworkTemplates(entity.id, { templates }, signal),
      (failure) => {
        if (isAccessFailure(failure)) onAccessDenied();
      },
    );
    if (result) {
      setLines(result.map((item) => item.templateRef).join("\n"));
      setSelected(result.find((item) => item.isDefault)?.templateRef ?? "");
      setSaved(true);
      onSaved(result.map((item) => item.templateRef));
      onDirty(false);
    }
  }
  return (
    <form
      className="card settings-form"
      aria-label={`vWork templates for ${entity.displayName}`}
      onSubmit={submit}
      noValidate
    >
      <h3>{entity.displayName} vWork templates</h3>
      <p>
        Enter one template reference per line. Each reference can belong to only one entity.
        References are not checked against vWork yet.
      </p>
      <label htmlFor={`${prefix}-refs`}>Template references</label>
      <textarea
        id={`${prefix}-refs`}
        value={lines}
        disabled={action.busy}
        aria-describedby={error ? `${prefix}-error` : undefined}
        onChange={(event) => {
          setLines(event.target.value);
          changed();
        }}
        rows={4}
      />
      <label htmlFor={`${prefix}-default`}>Default template</label>
      <select
        id={`${prefix}-default`}
        value={options.includes(selected) ? selected : ""}
        disabled={action.busy}
        aria-invalid={error === "Choose a default template."}
        aria-describedby={error === "Choose a default template." ? `${prefix}-error` : undefined}
        onChange={(event) => {
          setSelected(event.target.value);
          changed();
        }}
      >
        <option value="">Choose a default</option>
        {options.map((ref) => (
          <option key={ref} value={ref}>
            {ref}
          </option>
        ))}
      </select>
      {error ? (
        <p id={`${prefix}-error`} role="alert">
          {error}
        </p>
      ) : null}
      {action.error ? <Failure error={action.error} /> : null}
      {saved ? <Announce message="vWork templates saved." /> : null}
      <Button variant="primary" type="submit" busy={action.busy}>
        {action.busy ? "Saving…" : "Save vWork templates"}
      </Button>
    </form>
  );
}
