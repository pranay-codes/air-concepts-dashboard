import { useId } from "react";
import type { VisitAssessment } from "./contracts";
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

export function VisitOutcome({
  value,
  disabled,
  onChange,
}: {
  value: VisitAssessment;
  disabled: boolean;
  onChange(value: VisitAssessment): void;
}) {
  const id = useId();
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
