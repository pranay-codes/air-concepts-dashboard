import { useId } from "react";
import type { ScheduleVworkTemplate, VisitAssessment } from "./contracts";
import { outcomeLabels } from "../servicerequests/text";
import "../servicerequests/serviceRequests.css";

export const emptyAssessment: VisitAssessment = { outcome: "", findings: "", chargeable: false };

/** What is missing before a request visit can be completed, or null (SR-FR-13, 14). */
export function assessmentProblem(value: VisitAssessment): string | null {
  if (!value.outcome) return "Choose the visit outcome.";
  if (["QUOTE_NEEDED", "RESOLVED_ON_SITE"].includes(value.outcome) && !value.findings.trim())
    return "Record what you found on the visit.";
  return null;
}

/** DEF-005: the job type to send, only with "Quote needed": the person's choice, else the entity default. */
export function chosenTemplate(
  value: VisitAssessment,
  templates: ScheduleVworkTemplate[] | null | undefined,
): string | undefined {
  if (value.outcome !== "QUOTE_NEEDED" || !templates?.length) return undefined;
  if (value.vworkTemplateRef && templates.some((t) => t.id === value.vworkTemplateRef))
    return value.vworkTemplateRef;
  return undefined;
}

export function VisitOutcome({
  value,
  disabled,
  templates,
  canPrepareQuote = true,
  templatesFailed,
  onRetryTemplates,
  onChange,
}: {
  value: VisitAssessment;
  disabled: boolean;
  /** Available vWork templates. */
  templates?: ScheduleVworkTemplate[] | null;
  canPrepareQuote?: boolean;
  templatesFailed?: boolean;
  onRetryTemplates(): void;
  onChange(value: VisitAssessment): void;
}) {
  const id = useId();
  const jobType = chosenTemplate(value, templates);
  return (
    <fieldset
      className="request-outcome"
      disabled={disabled}
      onKeyDown={(event) => {
        // These fields belong to "Mark visit complete", not to the appointment form around them.
        if (event.key === "Enter" && event.target instanceof HTMLInputElement)
          event.preventDefault();
      }}
    >
      <legend>Visit outcome</legend>
      {Object.entries(outcomeLabels)
        .filter(([outcome]) => canPrepareQuote || outcome !== "QUOTE_NEEDED")
        .map(([outcome, label]) => (
          <label key={outcome}>
            <input
              type="radio"
              name={`${id}-outcome`}
              checked={value.outcome === outcome}
              onChange={() => onChange({ ...value, outcome })}
            />
            <span>{label}</span>
          </label>
        ))}
      {!canPrepareQuote ? (
        <p className="supporting">Quote creation requires Quotes write access.</p>
      ) : null}
      <div className="request-field">
        <label htmlFor={`${id}-findings`}>What did you find?</label>
        <textarea
          id={`${id}-findings`}
          rows={3}
          maxLength={4000}
          value={value.findings}
          onChange={(event) => onChange({ ...value, findings: event.target.value })}
        />
      </div>
      {value.outcome === "QUOTE_NEEDED" ? (
        <div className="request-field">
          <label htmlFor={`${id}-job-type`}>vWork job type</label>
          <select
            id={`${id}-job-type`}
            value={jobType ?? ""}
            disabled={!templates?.length}
            aria-describedby={`${id}-job-type-help`}
            onChange={(event) =>
              onChange({ ...value, vworkTemplateRef: event.target.value || undefined })
            }
          >
            <option value="">Choose a job type</option>
            {templates?.map((template) => (
              <option key={template.id} value={template.id}>
                {template.name}
                {template.isDefault ? " (default)" : ""}
              </option>
            ))}
          </select>
          <p id={`${id}-job-type-help`} className="supporting">
            When the quote is accepted, the vWork job is created from this template with these
            findings and the appointment notes.
          </p>
          {templatesFailed ? (
            <p>
              Templates could not be loaded. You can complete the visit, but the job may need to be
              created manually.{" "}
              <button type="button" onClick={onRetryTemplates}>
                Try again
              </button>
            </p>
          ) : templates === null || templates === undefined ? (
            <p role="status">Loading vWork templates…</p>
          ) : !templates.length ? (
            <p>
              No vWork templates are available. You can complete the visit, but the job may need to
              be created manually. Ask a Director to check the vWork connection and templates.
            </p>
          ) : null}
        </div>
      ) : null}
      <label>
        <input
          type="checkbox"
          checked={value.chargeable}
          onChange={(event) => onChange({ ...value, chargeable: event.target.checked })}
        />
        <span>This visit is chargeable</span>
      </label>
    </fieldset>
  );
}
