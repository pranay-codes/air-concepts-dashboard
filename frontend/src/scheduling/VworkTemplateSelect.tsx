import { useId } from "react";
import type { ScheduleVworkTemplate } from "./contracts";

/**
 * DEF-005 / DEF-097: the vWork job template choice, shared by the visit outcome and the draft quote so both offer the same
 * list, labels and loading, failure and empty states.
 */
export function VworkTemplateSelect({
  label = "vWork job type",
  value,
  templates,
  templatesFailed,
  disabled,
  invalid,
  help,
  failedText,
  emptyText,
  onRetryTemplates,
  onChange,
}: {
  label?: string;
  /** The chosen template ID, or empty. */
  value: string;
  /** Null or undefined while loading. */
  templates?: ScheduleVworkTemplate[] | null;
  templatesFailed?: boolean;
  disabled?: boolean;
  invalid?: boolean;
  help: string;
  failedText: string;
  emptyText: string;
  onRetryTemplates(): void;
  onChange(templateId: string): void;
}) {
  const id = useId();
  return (
    <div className="request-field">
      <label htmlFor={`${id}-job-type`}>{label}</label>
      <select
        id={`${id}-job-type`}
        value={value}
        disabled={disabled || !templates?.length}
        aria-invalid={invalid || undefined}
        aria-describedby={`${id}-job-type-help`}
        onChange={(event) => onChange(event.target.value)}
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
        {help}
      </p>
      {templatesFailed ? (
        <p>
          {failedText}{" "}
          <button type="button" onClick={onRetryTemplates}>
            Try again
          </button>
        </p>
      ) : templates === null || templates === undefined ? (
        <p role="status">Loading vWork templates…</p>
      ) : !templates.length ? (
        <p>{emptyText}</p>
      ) : null}
    </div>
  );
}
