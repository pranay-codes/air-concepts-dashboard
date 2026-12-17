import {
  CALENDAR_VIEWS,
  addDays,
  businessDate,
  dateLabel,
  type CalendarView,
} from "../calendarModel";

/** SCHED-CAL-01: one compact navigation row; view buttons collapse into a select on mobile. */
export function CalendarToolbar({
  day,
  view,
  label,
  mobile,
  onDay,
  onStep,
  onView,
  tools,
}: {
  day: string;
  view: CalendarView;
  label: string;
  mobile: boolean;
  onDay(day: string): void;
  onStep(direction: number): void;
  onView(view: CalendarView): void;
  /** Shown in the toolbar on mobile; desktop places them at the end of the filter bar. */
  tools: ToolsProps;
}) {
  return (
    <div className="cal-toolbar schedule-toolbar">
      <div className="cal-nav" role="group" aria-label="Calendar navigation">
        <button type="button" className="cal-today" onClick={() => onDay(businessDate())}>
          Today
        </button>
        <button
          type="button"
          className="cal-icon-button"
          aria-label="Previous"
          title="Previous period"
          onClick={() => onStep(-1)}
        >
          ‹
        </button>
        <button
          type="button"
          className="cal-icon-button"
          aria-label="Next"
          title="Next period"
          onClick={() => onStep(1)}
        >
          ›
        </button>
      </div>
      <h2 className="cal-range" aria-live="polite">
        {label}
      </h2>
      <label className="cal-date-picker schedule-date-picker">
        <span className="visually-hidden">Calendar date</span>
        <input type="date" value={day} onChange={(e) => e.target.value && onDay(e.target.value)} />
      </label>
      {mobile ? (
        <label className="cal-view-select">
          <span className="visually-hidden">Calendar view</span>
          <select value={view} onChange={(e) => onView(e.target.value as CalendarView)}>
            {CALENDAR_VIEWS.map((option) => (
              <option key={option.id} value={option.id}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
      ) : (
        <div className="cal-segmented cal-views" role="group" aria-label="Calendar view">
          {CALENDAR_VIEWS.map((option) => (
            <button
              key={option.id}
              type="button"
              aria-pressed={view === option.id}
              onClick={() => onView(option.id)}
            >
              {option.label}
            </button>
          ))}
        </div>
      )}
      {mobile ? <CalendarTools {...tools} /> : null}
    </div>
  );
}

type ToolsProps = {
  filtersOpen: boolean;
  filterCount: number;
  onFilters(): void;
  jobsOpen: boolean;
  onJobs(): void;
  refreshing: boolean;
  onRefresh(): void;
  hideJobs?: boolean;
};

export function CalendarTools({
  filtersOpen,
  filterCount,
  onFilters,
  jobsOpen,
  onJobs,
  refreshing,
  onRefresh,
  hideJobs,
}: ToolsProps) {
  return (
    <div className="cal-tools">
      <button
        type="button"
        aria-expanded={filtersOpen}
        aria-controls="schedule-filters"
        onClick={onFilters}
      >
        Filters{filterCount ? ` (${filterCount})` : ""}
      </button>
      {!hideJobs && (
        <button
          type="button"
          aria-expanded={jobsOpen}
          aria-controls="schedule-jobs"
          onClick={onJobs}
        >
          Unscheduled work {jobsOpen ? "›" : "‹"}
        </button>
      )}
      <button
        type="button"
        className="cal-icon-button"
        disabled={refreshing}
        aria-label={refreshing ? "Refreshing…" : "Refresh calendar"}
        title="Refresh calendar"
        onClick={onRefresh}
      >
        ↻
      </button>
    </div>
  );
}

/** SCHED-CAL-10: a horizontal strip of the surrounding days on mobile. */
export function DateStrip({ day, onDay }: { day: string; onDay(day: string): void }) {
  const today = businessDate();
  const days = Array.from({ length: 7 }, (_, i) => addDays(day, i - 3));
  return (
    <div className="cal-date-strip" role="group" aria-label="Nearby days">
      {days.map((date) => (
        <button
          key={date}
          type="button"
          aria-pressed={date === day}
          aria-current={date === today ? "date" : undefined}
          aria-label={dateLabel(date)}
          onClick={() => onDay(date)}
        >
          <span>
            {new Intl.DateTimeFormat("en-NZ", { weekday: "narrow", timeZone: "UTC" }).format(
              new Date(`${date}T12:00Z`),
            )}
          </span>
          <strong>{Number(date.slice(-2))}</strong>
        </button>
      ))}
    </div>
  );
}
