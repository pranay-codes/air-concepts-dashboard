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
  return templates.find((t) => t.isDefault)?.id;
}

export function VisitOutcome({
  value,
  disabled,
  templates,
  onChange,
}: {
  value: VisitAssessment;
  disabled: boolean;
  /** The entity's vWork templates; empty or missing hides the job type. */
  templates?: ScheduleVworkTemplate[] | null;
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
      {Object.entries(outcomeLabels).map(([outcome, label]) => (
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
      {value.outcome === "QUOTE_NEEDED" && templates?.length ? (
        <div className="request-field">
          <label htmlFor={`${id}-job-type`}>vWork job type</label>
          <select
            id={`${id}-job-type`}
            value={jobType ?? ""}
            aria-describedby={`${id}-job-type-help`}
            onChange={(event) =>
              onChange({ ...value, vworkTemplateRef: event.target.value || undefined })
            }
          >
            {jobType ? null : <option value="">Choose a job type</option>}
            {templates.map((template) => (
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
