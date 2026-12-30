import { useId } from "react";
import type { ScheduleVworkTemplate, VisitAssessment } from "./contracts";
import { outcomeLabels } from "../servicerequests/text";
import { VworkTemplateSelect } from "./VworkTemplateSelect";
import { QuoteLineEditor } from "../quotes/QuoteLineEditor";
import { hasProblems } from "../quotes/lines";
import "../servicerequests/serviceRequests.css";

export const emptyAssessment: VisitAssessment = { outcome: "", findings: "", chargeable: false };

/** What is missing before a request visit can be completed, or null (SR-FR-13, 14). */
export function assessmentProblem(value: VisitAssessment): string | null {
  if (!value.outcome) return "Choose the visit outcome.";
  if (["QUOTE_NEEDED", "RESOLVED_ON_SITE"].includes(value.outcome) && !value.findings.trim())
    return "Record what you found on the visit.";
  if (value.outcome === "QUOTE_NEEDED" && hasProblems(value.quoteLines ?? [], false))
    return "Check the quote details.";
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

function quoteGuidance(linked: boolean | undefined) {
  if (linked)
    return "Quote items are saved against this visit. The existing Xero quote will not be replaced.";
  if (linked === false)
    return "Completing the visit creates a draft quote in Xero. Pricing can be added later.";
  return "Completing the visit creates a draft quote in Xero, unless this request already has one. Pricing can be added later.";
}

export function VisitOutcome({
  value,
  disabled,
  templates,
  templatesFailed,
  submitted = false,
  onRetryTemplates,
  onChange,
  quoteLinked,
}: {
  value: VisitAssessment;
  disabled: boolean;
  /** Available vWork templates. */
  templates?: ScheduleVworkTemplate[] | null;
  templatesFailed?: boolean;
  submitted?: boolean;
  /** Whether the request already has a quote; undefined when that is not known. */
  quoteLinked?: boolean;
  onRetryTemplates(): void;
  onChange(value: VisitAssessment): void;
}) {
  const id = useId();
  const jobType = chosenTemplate(value, templates);
  return (
    <>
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
              onChange={() =>
                onChange({
                  ...value,
                  outcome,
                  // BUG-02: work done on site is normally charged for, so this starts ticked for that outcome only.
                  chargeable:
                    outcome === "RESOLVED_ON_SITE" ||
                    (value.outcome !== "RESOLVED_ON_SITE" && value.chargeable),
                })
              }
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
        {value.outcome === "QUOTE_NEEDED" ? (
          <VworkTemplateSelect
            value={jobType ?? ""}
            templates={templates}
            templatesFailed={templatesFailed}
            help="When the quote is accepted, the vWork job is created from this template with these findings and the appointment notes."
            failedText="Templates could not be loaded. You can complete the visit, but the job may need to be created manually."
            emptyText="No vWork templates are available. You can complete the visit, but the job may need to be created manually. Ask a Director to check the vWork connection and templates."
            onRetryTemplates={onRetryTemplates}
            onChange={(templateId) =>
              onChange({ ...value, vworkTemplateRef: templateId || undefined })
            }
          />
        ) : null}
        <label>
          <input
            type="checkbox"
            checked={value.chargeable}
            onChange={(event) => onChange({ ...value, chargeable: event.target.checked })}
          />
          <span>This visit is chargeable</span>
        </label>
        {value.outcome === "RESOLVED_ON_SITE" ? (
          <p className="supporting">
            {value.chargeable
              ? "A draft invoice is created in Xero for finance to price, when automatic draft invoices are on for this entity. It is not sent."
              : "No invoice is created for this visit."}
          </p>
        ) : null}
      </fieldset>
      {value.outcome === "QUOTE_NEEDED" ? (
        <section aria-labelledby={`${id}-quote-details`}>
          <h3 id={`${id}-quote-details`}>Quote details</h3>
          <p className="supporting">{quoteGuidance(quoteLinked)}</p>
          <QuoteLineEditor
            lines={value.quoteLines ?? []}
            submitted={submitted}
            disabled={disabled}
            onChange={(quoteLines) => onChange({ ...value, quoteLines })}
          />
        </section>
      ) : null}
    </>
  );
}
