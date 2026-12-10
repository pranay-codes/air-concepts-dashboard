import { useCallback, useEffect, useRef, useState } from "react";
import { isAccessFailure, isRecord } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import type { Entity, Profile } from "../api/contracts";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { PageHeader } from "../ui/PageHeader";
import { useRefreshOnSync } from "../sync/syncRevision";
import {
  addDays,
  businessDate,
  calendarRange,
  canEdit,
  dateLabel,
  localInput,
  overlaps,
  timeLabel,
  wallInstant,
  navigateDate,
  conflictingEntryIds,
  type CalendarView,
} from "./calendarModel";
import type { ScheduleChoice, ScheduleEntry } from "./contracts";
import { ScheduleForm, type ScheduleSelection } from "./ScheduleForm";
import { ScheduleSearch } from "./ScheduleSearch";
import "./scheduling.css";

export default function Scheduling({
  api,
  profile,
  entities,
  onDirty,
  onAccessDenied,
  onOpenJob,
  target,
  onTargetShown,
}: {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  onDirty(value: boolean): void;
  onAccessDenied(): void;
  onOpenJob(entity: string, external: string): void;
  target?: string | null;
  onTargetShown?(): void;
}) {
  const [day, setDay] = useState(businessDate);
  const [view, setView] = useState<CalendarView>("Week");
  const [entityFilter, setEntityFilter] = useState("");
  const [employeeFilter, setEmployeeFilter] = useState("");
  const [type, setType] = useState("");
  const [showCancelled, setCancelled] = useState(false);
  const [selection, setSelection] = useState<ScheduleSelection | null>(null);
  const [dirty, setDirty] = useState(false);
  const [targetError, setTargetError] = useState<unknown>(null);
  const [notice, setNotice] = useState("");
  const newButton = useRef<HTMLButtonElement>(null);
  const range = calendarRange(day, view);
  const accessKey = entities
    .map((e) => e.id)
    .sort()
    .join(",");
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.scheduleCalendar(range.from, range.to, signal);
      } catch (e) {
        if (!signal.aborted && isAccessFailure(e)) onAccessDenied();
        throw e;
      }
    },
    [api, range.from, range.to, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify([profile.subject, profile.role, accessKey, range]),
    load,
  );
  useRefreshOnSync(resource.revalidate, null);
  useEffect(() => {
    if (!target) return;
    const controller = new AbortController();
    api
      .scheduleEntry(target, controller.signal)
      .then((entry) => {
        if (controller.signal.aborted) return;
        setSelection({ id: entry.id, entry, day: localInput(entry.startsAt).slice(0, 10) });
        onTargetShown?.();
      })
      .catch((e) => {
        if (!controller.signal.aborted) {
          setTargetError(e);
          if (isAccessFailure(e)) onAccessDenied();
        }
      });
    return () => controller.abort();
  }, [api, target, onTargetShown, onAccessDenied]);
  const setPageDirty = useCallback(
    (value: boolean) => {
      setDirty(value);
      onDirty(value);
    },
    [onDirty],
  );
  const entries = resource.data?.entries ?? [];
  const employees = resource.data?.employees ?? [];
  function close() {
    if (dirty && !window.confirm("Discard unsaved scheduling changes?")) return;
    setSelection(null);
    setPageDirty(false);
    setTimeout(() => newButton.current?.focus(), 0);
  }
  function open(entry: ScheduleEntry) {
    setSelection({ id: entry.id, entry, day: localInput(entry.startsAt).slice(0, 10) });
    setNotice("");
  }
  function create(
    date = day,
    employeeId?: string,
    job?: ScheduleChoice,
    hour = 8,
    exactStart?: string,
  ) {
    const startsAt = exactStart ?? wallInstant(`${date}T${String(hour).padStart(2, "0")}:00`);
    setSelection({
      id: crypto.randomUUID(),
      day: date,
      employeeId,
      job,
      startsAt,
      endsAt: new Date(Date.parse(startsAt) + 3600000).toISOString(),
    });
    setNotice("");
  }
  function drop(
    event: React.DragEvent,
    date: string,
    employee?: string,
    hour = 8,
    exactStart?: string,
  ) {
    event.preventDefault();
    const resizeId = event.dataTransfer.getData("application/x-schedule-resize");
    const id = resizeId || event.dataTransfer.getData("application/x-schedule-entry");
    if (id) {
      const entry = entries.find((e) => e.id === id);
      if (!entry || !canEdit(profile, entry)) return;
      const slotStart = exactStart ?? wallInstant(`${date}T${String(hour).padStart(2, "0")}:00`);
      const startsAt = resizeId ? entry.startsAt : slotStart;
      const endsAt = new Date(
        resizeId
          ? Date.parse(slotStart) + 3600000
          : Date.parse(startsAt) + Date.parse(entry.endsAt) - Date.parse(entry.startsAt),
      ).toISOString();
      if (Date.parse(endsAt) <= Date.parse(startsAt)) {
        setNotice("Choose an end after the entry's start.");
        return;
      }
      setSelection({ id: entry.id, entry, day: date, startsAt, endsAt });
      setPageDirty(true);
      return;
    }
    try {
      const value: unknown = JSON.parse(event.dataTransfer.getData("application/x-schedule-job"));
      if (
        isRecord(value) &&
        typeof value.id === "string" &&
        typeof value.entityId === "string" &&
        typeof value.label === "string" &&
        entities.some((e) => e.id === value.entityId)
      )
        create(date, employee, value as ScheduleChoice, hour, exactStart);
    } catch {
      /* Ignore unrelated drag payloads. */
    }
  }
  const visibleType = (entry: ScheduleEntry) =>
    (!entityFilter || entry.entityId === entityFilter) && (!type || entry.kind === type);
  const active = entries.filter((entry) => showCancelled || entry.status !== "CANCELLED");
  const conflictIds = conflictingEntryIds(entries);
  function eventButton(entry: ScheduleEntry, employee?: string) {
    const shown = visibleType(entry);
    const clashes = conflictIds.has(entry.id);
    if (!shown)
      return (
        <span key={entry.id} className="schedule-busy">
          Busy · {timeLabel(entry.startsAt)}–{timeLabel(entry.endsAt)}
        </span>
      );
    return (
      <div key={entry.id}>
        <button
          type="button"
          className={`schedule-event ${entry.kind === "QUOTING" ? "quoting" : "operational"}${clashes ? " has-conflict" : ""}`}
          draggable={canEdit(profile, entry)}
          onDragStart={(event) =>
            event.dataTransfer.setData("application/x-schedule-entry", entry.id)
          }
          onClick={() => open(entry)}
        >
          <strong>
            {entry.kind === "QUOTING" ? "Quoting" : "Job"} ·{" "}
            {entry.externalJobId ?? entry.customerName}
          </strong>
          <span>
            {entry.entityName} · {timeLabel(entry.startsAt)}–{timeLabel(entry.endsAt)}
          </span>
          {!employee ? (
            <span>
              {entry.employeeIds
                .map((id) => employees.find((e) => e.id === id)?.name ?? "Inactive employee")
                .join(", ")}
            </span>
          ) : null}
          <span>
            {entry.status.replaceAll("_", " ")}
            {clashes ? " · Conflict" : ""}
            {entry.syncStatus ? ` · vWork ${entry.syncStatus.toLowerCase()}` : ""}
          </span>
        </button>
        {view === "Day" && canEdit(profile, entry) ? (
          <button
            type="button"
            draggable
            onDragStart={(event) => {
              event.stopPropagation();
              event.dataTransfer.setData("application/x-schedule-resize", entry.id);
            }}
            onClick={() => open(entry)}
            aria-label={`Change duration ${entry.customerName}`}
            className="schedule-slot"
          >
            Change duration ↔
          </button>
        ) : null}
      </div>
    );
  }
  function onDay(entry: ScheduleEntry, date: string) {
    return overlaps(
      entry.startsAt,
      entry.endsAt,
      wallInstant(`${date}T00:00`),
      wallInstant(`${addDays(date, 1)}T00:00`),
    );
  }
  const shownEmployees = employees.filter(
    (e) =>
      (e.active || entries.some((s) => s.employeeIds.includes(e.id))) &&
      (!employeeFilter || e.id === employeeFilter),
  );
  const days = Array.from({ length: view === "Month" ? 42 : view === "Week" ? 7 : 1 }, (_, i) =>
    addDays(range.from, i),
  );
  const dayStart = Date.parse(wallInstant(`${day}T00:00`));
  const dayEnd = Date.parse(wallInstant(`${addDays(day, 1)}T00:00`));
  const hours = Array.from({ length: (dayEnd - dayStart) / 3600000 }, (_, i) =>
    new Date(dayStart + i * 3600000).toISOString(),
  );
  if (selection)
    return (
      <ScheduleForm
        key={selection.id}
        api={api}
        profile={profile}
        entities={entities}
        employees={employees}
        selection={selection}
        onClose={close}
        onSaved={() => {
          setSelection(null);
          setPageDirty(false);
          resource.refresh();
          setNotice("Schedule saved. Operational entries show their separate vWork sync status.");
        }}
        onAccessDenied={onAccessDenied}
        onDirty={setPageDirty}
        onOpenJob={onOpenJob}
      />
    );
  return (
    <section aria-labelledby="scheduling-heading">
      <PageHeader
        title="Scheduling"
        headingId="scheduling-heading"
        context="All authorised connected entities · Pacific/Auckland"
      />
      <p className="schedule-sync-warning">
        Operational allocation is saved locally. vWork multi-period synchronisation requires
        provider confirmation; entries are marked Failed until a supported mapping is available.
      </p>
      {notice ? <p role="status">{notice}</p> : null}
      {targetError ? (
        <Failure
          error={targetError}
          onRetry={() => setTargetError(null)}
          label="Dismiss entry error"
        />
      ) : null}
      <div className="schedule-toolbar">
        <div role="group" aria-label="Calendar view">
          {(["Day", "Week", "Month"] as const).map((mode) => (
            <button
              key={mode}
              type="button"
              aria-pressed={view === mode}
              onClick={() => setView(mode)}
            >
              {mode}
            </button>
          ))}
        </div>
        <button type="button" onClick={() => setDay(navigateDate(day, view, -1))}>
          Previous
        </button>
        <button type="button" onClick={() => setDay(businessDate())}>
          Today
        </button>
        <label>
          Calendar date
          <input
            type="date"
            value={day}
            onChange={(e) => e.target.value && setDay(e.target.value)}
          />
        </label>
        <button type="button" onClick={() => setDay(navigateDate(day, view, 1))}>
          Next
        </button>
        <button ref={newButton} type="button" onClick={() => create()}>
          New schedule
        </button>
        <button type="button" onClick={resource.refresh}>
          Refresh calendar
        </button>
      </div>
      <div className="schedule-filters">
        <label>
          Entity filter
          <select value={entityFilter} onChange={(e) => setEntityFilter(e.target.value)}>
            <option value="">All entities</option>
            {entities.map((e) => (
              <option key={e.id} value={e.id}>
                {e.displayName}
              </option>
            ))}
          </select>
        </label>
        <label>
          Employee filter
          <select value={employeeFilter} onChange={(e) => setEmployeeFilter(e.target.value)}>
            <option value="">All employees</option>
            {employees.map((e) => (
              <option key={e.id} value={e.id}>
                {e.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          Activity filter
          <select value={type} onChange={(e) => setType(e.target.value)}>
            <option value="">All activities</option>
            <option value="QUOTING">Quoting appointments</option>
            <option value="OPERATIONAL">Operational jobs</option>
          </select>
        </label>
        <label>
          <input
            type="checkbox"
            checked={showCancelled}
            onChange={(e) => setCancelled(e.target.checked)}
          />
          Show cancelled history
        </label>
        <button
          type="button"
          onClick={() => {
            setEntityFilter("");
            setEmployeeFilter("");
            setType("");
            setCancelled(false);
          }}
        >
          Clear filters
        </button>
      </div>
      <p>
        {dateLabel(range.from)}–{dateLabel(addDays(range.to, -1))}. A free slot means no recorded
        commitment; leave and working hours are not modelled.
      </p>
      {resource.status === "loading" ? <Loading label="Loading local schedules…" /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry calendar" />
      ) : null}
      {resource.data?.truncated ? (
        <p role="alert">
          This range exceeds 2,000 entries. Choose a smaller date range. Conflict checks still
          include all commitments.
        </p>
      ) : null}
      {resource.data ? (
        <div aria-busy={resource.status === "refreshing"}>
          {!shownEmployees.length ? (
            <p>No employees are available for this view.</p>
          ) : view === "Month" ? (
            <div className="schedule-month" role="region" aria-label="Month calendar">
              {days.map((date) => (
                <section
                  key={date}
                  onDragOver={(e) => e.preventDefault()}
                  onDrop={(e) => drop(e, date)}
                >
                  <button type="button" className="schedule-slot" onClick={() => create(date)}>
                    {dateLabel(date)} · Add
                  </button>
                  {active
                    .filter(
                      (entry) =>
                        onDay(entry, date) &&
                        (!employeeFilter || entry.employeeIds.includes(employeeFilter)),
                    )
                    .map((entry) => eventButton(entry))}
                </section>
              ))}
            </div>
          ) : view === "Week" ? (
            <div
              className="schedule-scroll"
              role="region"
              aria-label="Weekly employee calendar"
              tabIndex={0}
            >
              <table className="schedule-week">
                <caption>Weekly employee commitments</caption>
                <thead>
                  <tr>
                    <th scope="col">Employee</th>
                    {days.map((date) => (
                      <th key={date} scope="col">
                        {dateLabel(date)}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {shownEmployees.map((person) => (
                    <tr key={person.id}>
                      <th scope="row">{person.name}</th>
                      {days.map((date) => (
                        <td
                          key={date}
                          onDragOver={(e) => e.preventDefault()}
                          onDrop={(e) => drop(e, date, person.id)}
                        >
                          <button
                            type="button"
                            className="schedule-slot"
                            onClick={() => create(date, person.id)}
                            aria-label={`Add schedule ${person.name} ${dateLabel(date)}`}
                          >
                            + Add
                          </button>
                          {active
                            .filter(
                              (entry) =>
                                entry.employeeIds.includes(person.id) && onDay(entry, date),
                            )
                            .map((entry) => eventButton(entry, person.id))}
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <div
              className="schedule-scroll"
              role="region"
              aria-label="Hourly employee timeline"
              tabIndex={0}
            >
              <table className="schedule-day">
                <caption>{dateLabel(day)} · Auckland hourly timeline</caption>
                <thead>
                  <tr>
                    <th scope="col">Employee</th>
                    {hours.map((hour) => (
                      <th key={hour} scope="col">
                        {timeLabel(hour)}{" "}
                        {hours.length !== 24
                          ? new Intl.DateTimeFormat("en-NZ", {
                              timeZone: "Pacific/Auckland",
                              timeZoneName: "shortOffset",
                            })
                              .formatToParts(new Date(hour))
                              .find((p) => p.type === "timeZoneName")?.value
                          : ""}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {shownEmployees.map((person) => (
                    <tr key={person.id}>
                      <th scope="row">{person.name}</th>
                      {hours.map((hour) => {
                        const wall = localInput(hour);
                        const start = hour;
                        const end = new Date(Date.parse(start) + 3600000).toISOString();
                        return (
                          <td
                            key={hour}
                            onDragOver={(e) => e.preventDefault()}
                            onDrop={(e) => drop(e, day, person.id, 8, start)}
                          >
                            <button
                              type="button"
                              className="schedule-slot"
                              onClick={() => create(day, person.id, undefined, 8, start)}
                              aria-label={`Add schedule ${person.name} ${wall}`}
                            >
                              +
                            </button>
                            {active
                              .filter(
                                (entry) =>
                                  entry.employeeIds.includes(person.id) &&
                                  overlaps(entry.startsAt, entry.endsAt, start, end),
                              )
                              .map((entry) => eventButton(entry, person.id))}
                          </td>
                        );
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ) : null}
      <section className="card schedule-queue">
        <h2>Unscheduled jobs</h2>
        <p>
          Browse active jobs across authorised connected entities. Select or drag a job onto a
          calendar slot. Scheduled jobs remain available through New schedule for additional work
          periods.
        </p>
        <label>
          Queue entity
          <select value={entityFilter} onChange={(e) => setEntityFilter(e.target.value)}>
            <option value="">All entities</option>
            {entities.map((e) => (
              <option key={e.id} value={e.id}>
                {e.displayName}
              </option>
            ))}
          </select>
        </label>
        {
          <ScheduleSearch
            key={entityFilter}
            api={api}
            entityId={entityFilter}
            type="JOBS"
            queue
            onChoose={(job) => create(day, undefined, job)}
          />
        }
      </section>
    </section>
  );
}
