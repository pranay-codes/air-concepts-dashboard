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
  timeLabel,
  wallInstant,
  navigateDate,
  conflictingEntryIds,
  type CalendarView,
} from "./calendarModel";
import { jobLabel, type ScheduleChoice, type ScheduleEntry } from "./contracts";
import { ScheduleForm, type ScheduleSelection } from "./ScheduleForm";
import { ScheduleSearch } from "./ScheduleSearch";
import { ScheduleRequestQueue } from "./ScheduleRequestQueue";
import { ScheduleCalendar } from "./ScheduleCalendar";
import type { RequestBooking } from "../servicerequests/navigation";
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
  onRecordChange,
  booking,
  onBookingShown,
}: {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  onDirty(value: boolean): void;
  onAccessDenied(): void;
  onOpenJob(entity: string, external: string): void;
  target?: string | null;
  onTargetShown?(): void;
  onRecordChange?(id: string | null, entityId?: string): void;
  /** A service request that asked to book its assessment visit. */
  booking?: RequestBooking | null;
  onBookingShown?(): void;
}) {
  const [day, setDay] = useState(businessDate);
  const [view, setView] = useState<CalendarView>("Week");
  const [entityFilter, setEntityFilter] = useState("");
  const [employeeFilter, setEmployeeFilter] = useState("");
  const [type, setType] = useState("");
  const [showCancelled, setCancelled] = useState(false);
  const [selection, setSelection] = useState<ScheduleSelection | null>(() =>
    // A visit booked from a request starts tomorrow, so its default time is never already past.
    booking ? { id: crypto.randomUUID(), day: addDays(businessDate(), 1), booking } : null,
  );
  const [dirty, setDirty] = useState(false);
  const [previousTarget, setPreviousTarget] = useState(target);
  if (target !== previousTarget) {
    setPreviousTarget(target);
    if (!target) setSelection(null);
  }
  const [targetError, setTargetError] = useState<unknown>(null);
  const [notice, setNotice] = useState("");
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [jobsOpen, setJobsOpen] = useState(true);
  const [queueRevision, setQueueRevision] = useState(0);
  const newButton = useRef<HTMLButtonElement>(null);
  const requestDrop = useRef<AbortController | null>(null);
  const range = calendarRange(day, view);
  const accessKey = entities
    .map((e) => e.id)
    .sort()
    .join(",");
  useEffect(() => () => requestDrop.current?.abort(), [entityFilter, accessKey]);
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
  const { revalidate } = resource;
  const refreshAll = useCallback(() => {
    revalidate();
    setQueueRevision((value) => value + 1);
  }, [revalidate]);
  useRefreshOnSync(refreshAll, null);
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
  useEffect(() => {
    if (booking) onBookingShown?.();
  }, [booking, onBookingShown]);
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
    // A further work period replaced the editor that opened it, so its opener no longer exists.
    if (selection?.from) requestAnimationFrame(() => newButton.current?.focus());
    setSelection(null);
    if (target) onRecordChange?.(null);
    setPageDirty(false);
  }
  function addPeriod(entry: ScheduleEntry) {
    if (!entry.jobId || !entry.externalJobId) return;
    const date = addDays(localInput(entry.startsAt).slice(0, 10), 1);
    const sameTime = (instant: string, onDate: string) => {
      try {
        return wallInstant(`${onDate}T${localInput(instant).slice(11)}`);
      } catch {
        return new Date(Date.parse(instant) + 86400000).toISOString();
      }
    };
    const startsAt = sameTime(entry.startsAt, date);
    setSelection({
      id: crypto.randomUUID(),
      day: date,
      employeeId: entry.employeeIds[0],
      entityId: entry.entityId,
      job: {
        id: entry.jobId,
        entityId: entry.entityId,
        label: jobLabel(entry) ?? entry.externalJobId,
        customerName: entry.customerName,
        description: entry.description,
        schedulingStatus: "Scheduled",
      },
      startsAt,
      endsAt: new Date(
        Date.parse(startsAt) + Date.parse(entry.endsAt) - Date.parse(entry.startsAt),
      ).toISOString(),
      from: entry,
    });
    setNotice("");
  }
  function open(entry: ScheduleEntry) {
    requestDrop.current?.abort();
    onRecordChange?.(entry.id, entry.entityId);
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
    requestDrop.current?.abort();
    const startsAt = exactStart ?? wallInstant(`${date}T${String(hour).padStart(2, "0")}:00`);
    setSelection({
      id: crypto.randomUUID(),
      day: date,
      employeeId,
      entityId: entityFilter || undefined,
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
    const requestPayload = event.dataTransfer.getData("application/x-schedule-request");
    if (requestPayload) {
      if (selection) {
        setNotice("Finish or close the current schedule before scheduling a request.");
        return;
      }
      try {
        const value: unknown = JSON.parse(requestPayload);
        if (
          !isRecord(value) ||
          typeof value.id !== "string" ||
          typeof value.entityId !== "string" ||
          !entities.some((entity) => entity.id === value.entityId) ||
          (entityFilter && entityFilter !== value.entityId) ||
          !api.serviceRequests
        )
          return;
        if (dirty && !window.confirm("Discard unsaved scheduling changes?")) return;
        requestDrop.current?.abort();
        const controller = new AbortController();
        requestDrop.current = controller;
        const expectedEntity = value.entityId;
        const startsAt = exactStart ?? wallInstant(`${date}T${String(hour).padStart(2, "0")}:00`);
        void api.serviceRequests
          .get(value.id, controller.signal)
          .then((detail) => {
            if (controller.signal.aborted) return;
            const s = detail.summary;
            if (s.entityId !== expectedEntity) throw new Error("Entity changed");
            setSelection({
              id: crypto.randomUUID(),
              day: date,
              employeeId: employee,
              startsAt,
              endsAt: new Date(Date.parse(startsAt) + 3600000).toISOString(),
              booking: {
                requestId: s.id,
                reference: s.reference,
                entityId: s.entityId,
                customerName: s.customerName,
                contactDetails: detail.contactDetails,
                siteAddress: s.siteAddress,
                description: s.issueDescription,
                contact: detail.contact
                  ? { id: detail.contact.id, name: detail.contact.name ?? s.customerName }
                  : null,
              },
            });
            setPageDirty(false);
            setNotice("");
          })
          .catch((error: unknown) => {
            if (!controller.signal.aborted) {
              setTargetError(error);
              if (isAccessFailure(error)) onAccessDenied();
            }
          });
      } catch {
        setNotice("Could not schedule that request. Select it from the list to try again.");
      }
      return;
    }
    const resizeId = event.dataTransfer.getData("application/x-schedule-resize");
    const id = resizeId || event.dataTransfer.getData("application/x-schedule-entry");
    if (id) {
      const entry = entries.find((e) => e.id === id);
      if (!entry || !canEdit(profile, entry, resource.data?.serviceManagerEntityIds)) return;
      let slotStart: string;
      try {
        slotStart =
          exactStart ??
          wallInstant(
            `${date}T${resizeId ? `${String(hour).padStart(2, "0")}:00` : localInput(entry.startsAt).slice(11)}`,
          );
      } catch {
        setNotice(
          "That Auckland time does not exist because of daylight saving. Choose another slot or edit the time in the schedule form.",
        );
        return;
      }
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
      <div key={entry.id} className="schedule-activity">
        <button
          type="button"
          className={`schedule-event ${entry.kind === "QUOTING" ? "quoting" : "operational"}${clashes ? " has-conflict" : ""}`}
          draggable={canEdit(profile, entry, resource.data?.serviceManagerEntityIds)}
          onDragStart={(event) =>
            event.dataTransfer.setData("application/x-schedule-entry", entry.id)
          }
          onClick={() => open(entry)}
        >
          <strong>
            {entry.kind === "QUOTING" ? "Quoting" : "Job"} ·{" "}
            {entry.externalJobId
              ? `${jobLabel(entry)} · ${entry.customerName}`
              : entry.customerName}
          </strong>
          <span className="schedule-event-time">
            {localInput(entry.startsAt).slice(0, 10) !== localInput(entry.endsAt).slice(0, 10)
              ? `${dateLabel(localInput(entry.startsAt).slice(0, 10))} ${timeLabel(entry.startsAt)} – ${dateLabel(localInput(entry.endsAt).slice(0, 10))} ${timeLabel(entry.endsAt)}`
              : `${timeLabel(entry.startsAt)}–${timeLabel(entry.endsAt)}`}
          </span>
          <span>{entry.entityName}</span>
          {!employee && view !== "Month" ? (
            <span>
              {entry.employeeIds
                .map((id) => employees.find((e) => e.id === id)?.name ?? "Inactive employee")
                .join(", ")}
            </span>
          ) : null}
          {entry.status !== "SCHEDULED" || clashes || entry.syncStatus ? (
            <span
              className={entry.syncStatus === "FAILED" || clashes ? "schedule-event-warning" : ""}
            >
              {entry.status !== "SCHEDULED"
                ? entry.status[0] + entry.status.slice(1).toLowerCase().replaceAll("_", " ")
                : ""}
              {clashes ? " · Conflict" : ""}
              {entry.syncStatus ? ` · vWork ${entry.syncStatus.toLowerCase()}` : ""}
            </span>
          ) : null}
        </button>
        {view === "Day" && canEdit(profile, entry, resource.data?.serviceManagerEntityIds) ? (
          <button
            type="button"
            draggable
            onDragStart={(event) => {
              event.stopPropagation();
              event.dataTransfer.setData("application/x-schedule-resize", entry.id);
            }}
            onClick={() => open(entry)}
            aria-label={`Change duration ${entry.customerName}`}
            className="schedule-resize"
          >
            Change duration ↔
          </button>
        ) : null}
      </div>
    );
  }
  const shownEmployees = employees.filter(
    (e) =>
      (e.active || entries.some((s) => s.employeeIds.includes(e.id))) &&
      (!employeeFilter || e.id === employeeFilter),
  );
  const filterCount = [entityFilter, employeeFilter, type, showCancelled].filter(Boolean).length;
  function saved() {
    setSelection(null);
    setPageDirty(false);
    resource.revalidate();
    setQueueRevision((value) => value + 1);
    setNotice("Schedule updated. Check each operational entry for its separate vWork sync status.");
    return newButton.current;
  }
  return (
    <section className="scheduling-workspace" aria-labelledby="scheduling-heading">
      <PageHeader
        title="Scheduling"
        headingId="scheduling-heading"
        context="Shared commitments across authorised entities · Pacific/Auckland"
        actions={
          <button
            ref={newButton}
            type="button"
            className="primary"
            onClick={() => create(day, employeeFilter || undefined)}
          >
            <span aria-hidden="true">+</span> New schedule
          </button>
        }
      />
      <div className="schedule-toolbar">
        <div role="group" aria-label="Calendar navigation">
          <button type="button" onClick={() => setDay(businessDate())}>
            Today
          </button>
          <button
            type="button"
            aria-label="Previous"
            title="Previous period"
            onClick={() => setDay(navigateDate(day, view, -1))}
          >
            ‹
          </button>
          <button
            type="button"
            aria-label="Next"
            title="Next period"
            onClick={() => setDay(navigateDate(day, view, 1))}
          >
            ›
          </button>
        </div>
        <label className="schedule-date-picker">
          <span className="visually-hidden">Calendar date</span>
          <input
            type="date"
            value={day}
            onChange={(e) => e.target.value && setDay(e.target.value)}
          />
        </label>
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
        <button
          type="button"
          aria-expanded={filtersOpen}
          aria-controls="schedule-filters"
          onClick={() => setFiltersOpen(!filtersOpen)}
        >
          Filters{filterCount ? ` (${filterCount})` : ""}
        </button>
        <button
          type="button"
          aria-expanded={jobsOpen}
          aria-controls="schedule-jobs"
          onClick={() => setJobsOpen(!jobsOpen)}
        >
          Jobs panel {jobsOpen ? "›" : "‹"}
        </button>
        <button type="button" disabled={resource.status === "refreshing"} onClick={refreshAll}>
          {resource.status === "refreshing" ? "Refreshing…" : "Refresh calendar"}
        </button>
      </div>
      {filtersOpen ? (
        <div id="schedule-filters" className="schedule-filters">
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
          <label className="schedule-check">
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
      ) : null}
      <div className="schedule-range">
        <strong>
          {view === "Month"
            ? new Intl.DateTimeFormat("en-NZ", {
                month: "long",
                year: "numeric",
                timeZone: "UTC",
              }).format(new Date(`${day}T12:00Z`))
            : view === "Day"
              ? dateLabel(day)
              : `${dateLabel(range.from)} – ${dateLabel(addDays(range.to, -1))}`}
        </strong>
        <span>
          {
            active
              .filter(visibleType)
              .filter((e) => !employeeFilter || e.employeeIds.includes(employeeFilter)).length
          }{" "}
          commitments{filterCount ? " · Filters applied; other commitments appear as Busy" : ""}
        </span>
      </div>
      {notice ? (
        <p role="status" className="schedule-notice">
          {notice}
        </p>
      ) : null}
      {targetError ? (
        <Failure
          error={targetError}
          onRetry={() => setTargetError(null)}
          label="Dismiss entry error"
        />
      ) : null}
      <div className={`schedule-layout${jobsOpen ? " with-jobs" : ""}`}>
        <div className="schedule-calendar-pane" aria-busy={resource.status === "refreshing"}>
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
            <ScheduleCalendar
              day={day}
              view={view}
              from={range.from}
              employees={shownEmployees}
              entries={active.filter(
                (e) => !employeeFilter || e.employeeIds.includes(employeeFilter),
              )}
              renderEntry={eventButton}
              onCreate={(date, employee, start) => create(date, employee, undefined, 8, start)}
              onDrop={(event, date, employee, start) => drop(event, date, employee, 8, start)}
              onDay={(date) => {
                setDay(date);
                setView("Day");
              }}
            />
          ) : null}
          <div className="schedule-legend">
            <span className="quoting">Quoting appointment</span>
            <span className="operational">Operational job</span>
            <span className="busy">Other commitment</span>
          </div>
          <p className="supporting schedule-help">
            Select an empty slot to schedule. Empty slots mean no recorded commitment, not confirmed
            availability. Select a card to view or change it; dragging opens the same form for
            confirmation.
          </p>
          {view === "Day" ? (
            <p className="supporting schedule-help">
              Keyboard: use Up/Down arrows to choose an hour, Home/End for the start/end of day, and
              Enter to schedule.
            </p>
          ) : null}
          <details className="schedule-sync-help">
            <summary>vWork synchronisation information</summary>
            <p>
              Operational allocation is saved locally. Independent work periods require a verified
              vWork mapping; failed entries have not been sent. Open an entry for its sync status
              and next steps.
            </p>
          </details>
        </div>
        {jobsOpen ? (
          <aside
            id="schedule-jobs"
            className="schedule-queue"
            aria-labelledby="schedule-queue-heading"
          >
            <h2 id="schedule-queue-heading">Unscheduled jobs</h2>
            <p className="supporting">Select a job or drag it onto the calendar.</p>
            <label>
              Calendar and jobs entity
              <select value={entityFilter} onChange={(e) => setEntityFilter(e.target.value)}>
                <option value="">All entities</option>
                {entities.map((e) => (
                  <option key={e.id} value={e.id}>
                    {e.displayName}
                  </option>
                ))}
              </select>
            </label>
            <ScheduleSearch
              key={entityFilter}
              api={api}
              entityId={entityFilter}
              type="JOBS"
              queue
              entities={entities}
              revision={queueRevision}
              onChoose={(job) => create(day, employeeFilter || undefined, job)}
            />
            <ScheduleRequestQueue
              key={`requests-${profile.subject}-${profile.role}-${accessKey}-${entityFilter}`}
              api={api}
              entityId={entityFilter}
              revision={queueRevision}
              onAccessDenied={onAccessDenied}
              onChoose={(request) => {
                requestDrop.current?.abort();
                setSelection({
                  id: crypto.randomUUID(),
                  day: addDays(businessDate(), 1),
                  booking: request,
                });
                setNotice("");
              }}
            />
            <p className="supporting">
              For another work period on a scheduled job, choose New schedule → Operational job.
            </p>
          </aside>
        ) : null}
      </div>
      {/* A visit booked from a request waits for the staff list, so the default employee is selected. */}
      {selection && (!selection.booking || resource.data) ? (
        <ScheduleForm
          key={selection.id}
          api={api}
          profile={profile}
          entities={entities}
          employees={employees}
          knownEntries={entries}
          selection={selection}
          onClose={close}
          onSaved={saved}
          onPartialSave={refreshAll}
          onAddPeriod={addPeriod}
          onAccessDenied={onAccessDenied}
          onDirty={setPageDirty}
          onOpenJob={onOpenJob}
          serviceManagerEntityIds={resource.data?.serviceManagerEntityIds}
        />
      ) : null}
    </section>
  );
}
