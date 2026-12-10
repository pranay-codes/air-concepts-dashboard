import { useState } from "react";
import { dateLabel, wallTimeCandidates } from "./calendarModel";
import {
  durationLabel,
  moveStart,
  setDuration,
  setEnd,
  tryResolvePeriod,
  type WorkPeriod,
} from "./scheduleFormModel";

const QUICK_MINUTES = [30, 60, 120, 240, 480];

function Offset({
  label,
  value,
  offset,
  onChange,
}: {
  label: "Start" | "End";
  value: string;
  offset: number;
  onChange(offset: number): void;
}) {
  // Two instants can share a wall time at the autumn transition.
  const options = wallTimeCandidates(value);
  if (options.length < 2) return null;
  return (
    <label>
      {label} daylight-saving offset
      <select value={offset} onChange={(e) => onChange(Number(e.target.value))}>
        <option value={-1}>Choose an offset</option>
        {options.map((instant, i) => (
          <option key={instant} value={i}>
            {i === 0 ? "NZDT (UTC+13)" : "NZST (UTC+12)"}
          </option>
        ))}
      </select>
    </label>
  );
}

function PeriodFields({
  period,
  index,
  count,
  saved,
  error,
  startRef,
  onChange,
  onRemove,
}: {
  period: WorkPeriod;
  index: number;
  count: number;
  saved: boolean;
  error?: string;
  startRef?: React.Ref<HTMLInputElement>;
  onChange(period: WorkPeriod): void;
  onRemove(): void;
}) {
  const [expanded, setExpanded] = useState(false);
  const multiDay = expanded || (!!period.endDate && period.endDate !== period.startDate);
  const resolved = tryResolvePeriod(period);
  const length = resolved ? Date.parse(resolved.endsAt) - Date.parse(resolved.startsAt) : 0;
  const errorId = `period-error-${period.id}`;
  const invalid = {
    "aria-invalid": error ? true : undefined,
    "aria-describedby": error ? errorId : undefined,
  };
  return (
    <fieldset className="schedule-period" disabled={saved}>
      <legend className={count > 1 ? "" : "visually-hidden"}>Work period {index + 1}</legend>
      {saved ? <p className="badge success">Saved</p> : null}
      <div className={`schedule-time-row${multiDay ? " multi-day" : ""}`}>
        <label>
          Date
          <input
            type="date"
            {...invalid}
            value={period.startDate}
            onChange={(e) => onChange(moveStart(period, e.target.value, period.startTime))}
          />
        </label>
        <label>
          Start time
          <input
            type="time"
            ref={startRef}
            {...invalid}
            value={period.startTime}
            onChange={(e) => onChange(moveStart(period, period.startDate, e.target.value))}
          />
        </label>
        {multiDay ? (
          <label>
            End date
            <input
              type="date"
              {...invalid}
              value={period.endDate}
              onChange={(e) => onChange(setEnd(period, e.target.value, period.endTime))}
            />
          </label>
        ) : null}
        <label>
          End time
          <input
            type="time"
            {...invalid}
            value={period.endTime}
            onChange={(e) => onChange(setEnd(period, period.endDate, e.target.value))}
          />
        </label>
      </div>
      <Offset
        label="Start"
        value={`${period.startDate}T${period.startTime}`}
        offset={period.startOffset}
        onChange={(startOffset) => onChange({ ...period, startOffset, startInstant: null })}
      />
      <Offset
        label="End"
        value={`${period.endDate}T${period.endTime}`}
        offset={period.endOffset}
        onChange={(endOffset) => onChange({ ...period, endOffset, endInstant: null })}
      />
      <div className="schedule-duration">
        <span className="supporting">
          {resolved ? `Duration: ${durationLabel(length)}` : "Duration: not set"}
        </span>
        <div role="group" aria-label="Set duration">
          {QUICK_MINUTES.map((minutes) => (
            <button
              key={minutes}
              type="button"
              aria-pressed={length === minutes * 60000}
              onClick={() => onChange(setDuration(period, minutes))}
            >
              {durationLabel(minutes * 60000)}
            </button>
          ))}
        </div>
        {!multiDay ? (
          <button type="button" className="text-button" onClick={() => setExpanded(true)}>
            Ends on another day
          </button>
        ) : null}
        {count > 1 && !saved ? (
          <button
            type="button"
            className="text-button"
            aria-label={`Remove work period ${index + 1}`}
            title={period.startDate ? dateLabel(period.startDate) : undefined}
            onClick={onRemove}
          >
            Remove
          </button>
        ) : null}
      </div>
      {error ? (
        <p id={errorId} className="schedule-field-error">
          {error}
        </p>
      ) : null}
    </fieldset>
  );
}

export function SchedulePeriods({
  periods,
  savedIds,
  errors,
  canAdd,
  startRef,
  onChange,
  onRemove,
  onAdd,
}: {
  periods: WorkPeriod[];
  savedIds: string[];
  errors: Record<string, string>;
  canAdd: boolean;
  startRef: React.Ref<HTMLInputElement>;
  onChange(period: WorkPeriod): void;
  onRemove(id: string): void;
  onAdd(): void;
}) {
  return (
    <div className="schedule-periods">
      {periods.map((period, index) => (
        <PeriodFields
          key={period.id}
          period={period}
          index={index}
          count={periods.length}
          saved={savedIds.includes(period.id)}
          error={errors[period.id]}
          startRef={index === 0 ? startRef : undefined}
          onChange={onChange}
          onRemove={() => onRemove(period.id)}
        />
      ))}
      {canAdd ? (
        <button type="button" className="schedule-add-period" onClick={onAdd}>
          Add work period
        </button>
      ) : null}
    </div>
  );
}
