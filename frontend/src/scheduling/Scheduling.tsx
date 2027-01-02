import { canAddPeriod, matchesActivity } from "./jobTypes";
import { Button } from "../ui/Action";
import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type TouchEvent,
} from "react";
import { isAccessFailure, isRecord } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import type { Entity, Profile } from "../api/contracts";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { PageHeader } from "../ui/PageHeader";
import { Modal } from "../ui/Modal";
import { useMediaQuery } from "../ui/useMediaQuery";
import { useRefreshOnSync } from "../sync/syncRevision";
import {
  addDays,
  bookingDay,
  businessDate,
  calendarRange,
  canEdit,
  localInput,
  wallInstant,
  navigateDate,
  conflictingEntryIds,
  rangeLabel,
  type CalendarView,
} from "./calendarModel";
import {
  readPreferences,
  writePreferences,
  type CalendarPreferences,
  type EmployeeMode,
} from "./calendarPreferences";
import { entityColours, initials, NEUTRAL_COLOUR } from "./calendarColours";
import {
  jobLabel,
  type ScheduleChoice,
  type ScheduleEmployee,
  type ScheduleEntry,
} from "./contracts";
import { ScheduleForm, type ScheduleSelection } from "./ScheduleForm";
import { ScheduleSearch } from "./ScheduleSearch";
import { ScheduleRequestQueue } from "./ScheduleRequestQueue";
import { ScheduleCalendar } from "./ScheduleCalendar";
import { CalendarToolbar, CalendarTools, DateStrip } from "./calendar/CalendarToolbar";
import { EmployeeFilter } from "./calendar/EmployeeFilter";
import { EventPreview, type PreviewState } from "./calendar/EventPreview";
import {
  ENTRY_DRAG,
  OFFSET_DRAG,
  RESIZE_DRAG,
  type CalendarActions,
  type CalendarPerson,
  type CardContext,
} from "./calendar/types";
import { requestBooking, type RequestBooking } from "../servicerequests/navigation";
import "./scheduling.css";
import "./calendar/calendar.css";

const MOBILE = "(max-width: 47.99rem)";
const QUARTER = 15 * 60000;
const DST_NOTICE =
  "That Auckland time does not exist because of daylight saving. Choose another slot or edit the time in the schedule form.";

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
  jobBooking,
  onBookingShown,
  readOnly = false,
  canPrepareQuote = true,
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
  /** A vWork job another page asked to schedule. */
  jobBooking?: ScheduleChoice | null;
  onBookingShown?(): void;
  readOnly?: boolean;
  canPrepareQuote?: boolean;
}) {
  const mobile = useMediaQuery(MOBILE);
  const coarse = useMediaQuery("(pointer: coarse)");
  const [preferences, setPreferences] = useState<CalendarPreferences>(() =>
    readPreferences(profile.subject),
  );
  const updatePreferences = useCallback(
    (change: Partial<CalendarPreferences>) =>
      setPreferences((current) => {
        const next = { ...current, ...change };
        writePreferences(profile.subject, next);
        return next;
      }),
    [profile.subject],
  );
  const [day, setDay] = useState(businessDate);
  // SCHED-CAL-02: the remembered view, else Week on desktop and Day on mobile.
  const view: CalendarView = preferences.view ?? (mobile ? "Day" : "Week");
  const setView = (value: CalendarView) => updatePreferences({ view: value });
  // A remembered entity applies only while the user is still authorised for it.
  const entityFilter = entities.some((e) => e.id === preferences.entityId)
    ? preferences.entityId
    : "";
  const setEntityFilter = (value: string) => updatePreferences({ entityId: value });
  const [type, setType] = useState("");
  const [showCancelled, setCancelled] = useState(false);
  const [selection, setSelection] = useState<ScheduleSelection | null>(() =>
    // Without a preferred date a visit booked from a request starts tomorrow, so its default time is never already past.
    booking
      ? {
          id: crypto.randomUUID(),
          day: bookingDay(booking.preferredDate),
          dayChosen: false,
          booking,
        }
      : jobBooking
        ? {
            id: crypto.randomUUID(),
            day: addDays(businessDate(), 1),
            entityId: jobBooking.entityId,
            job: jobBooking,
          }
        : null,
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
  const [jobsOpen, setJobsOpen] = useState(
    () => !(typeof window.matchMedia === "function" && window.matchMedia(MOBILE).matches),
  );
  const [queueRevision, setQueueRevision] = useState(0);
  const [preview, setPreview] = useState<PreviewState | null>(null);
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
    if (booking || jobBooking) onBookingShown?.();
  }, [booking, jobBooking, onBookingShown]);
  const setPageDirty = useCallback(
    (value: boolean) => {
      setDirty(value);
      onDirty(value);
    },
    [onDirty],
  );
  const data = resource.data;
  // Keep the employee roster while another date range loads, so the grid and legend do not flicker.
  // It is keyed by user and access, and commitments themselves are never carried across ranges.
  const rosterKey = `${profile.subject}|${profile.role}|${accessKey}`;
  const [roster, setRoster] = useState<{ key: string; employees: ScheduleEmployee[] } | null>(null);
  if (data && (roster?.key !== rosterKey || roster.employees !== data.employees))
    setRoster({ key: rosterKey, employees: data.employees });
  const cachedRoster = roster?.key === rosterKey ? roster.employees : null;
  const entries = useMemo(() => data?.entries ?? [], [data]);
  const employees = useMemo(() => data?.employees ?? cachedRoster ?? [], [data, cachedRoster]);
  const serviceManagerEntityIds = data?.serviceManagerEntityIds;

  // SCHED-CAL-03: colours come from every authorised entity so filtering never changes them.
  const colours = useMemo(() => entityColours(entities), [entities]);
  const people = useMemo<CalendarPerson[]>(
    () =>
      employees
        .filter((e) => e.active || entries.some((s) => s.employeeIds.includes(e.id)))
        .map((e) => ({ ...e, initials: initials(e.name) })),
    [employees, entries],
  );
  const peopleById = useMemo(() => {
    const map = new Map<string, CalendarPerson>();
    for (const e of employees) map.set(e.id, { ...e, initials: initials(e.name) });
    return map;
  }, [employees]);
  const meAvailable = people.some((p) => p.id === profile.subject);
  const mode: EmployeeMode =
    preferences.employeeMode === "mine" && !meAvailable ? "all" : preferences.employeeMode;
  const shownIds = useMemo(() => {
    const ids =
      mode === "all"
        ? people.map((p) => p.id)
        : mode === "mine"
          ? [profile.subject]
          : preferences.selectedEmployeeIds;
    const available = new Set(people.map((p) => p.id));
    return new Set(ids.filter((id) => available.has(id)));
  }, [mode, people, profile.subject, preferences.selectedEmployeeIds]);
  const shownPeople = useMemo(() => people.filter((p) => shownIds.has(p.id)), [people, shownIds]);
  const active = useMemo(
    () => entries.filter((entry) => showCancelled || entry.status !== "CANCELLED"),
    [entries, showCancelled],
  );
  const shownEntries = useMemo(
    () => active.filter((entry) => entry.employeeIds.some((id) => shownIds.has(id))),
    [active, shownIds],
  );
  // Conflicts are computed from every loaded commitment, before any filter (FR-01, AC-02).
  const conflicts = useMemo(() => conflictingEntryIds(entries), [entries]);
  const allowDrag = !coarse && !readOnly;
  const ctx = useMemo<CardContext>(
    () => ({
      people: peopleById,
      entityColours: colours,
      isVisible: (entry) =>
        (!entityFilter || entry.entityId === entityFilter) && matchesActivity(entry, type),
      conflicts,
      canDrag: (entry) => allowDrag && canEdit(profile, entry, serviceManagerEntityIds),
      selectedId: preview?.kind === "entry" ? preview.entry.id : null,
    }),
    [
      peopleById,
      colours,
      entityFilter,
      type,
      conflicts,
      allowDrag,
      profile,
      serviceManagerEntityIds,
      preview,
    ],
  );
  /** With one employee in view, new schedules start with that employee selected. */
  const defaultEmployee = shownPeople.length === 1 ? shownPeople[0]!.id : undefined;

  function close() {
    if (dirty && !window.confirm("Discard unsaved scheduling changes?")) return;
    // A further work period replaced the editor that opened it, so its opener no longer exists.
    if (selection?.from) requestAnimationFrame(() => newButton.current?.focus());
    setSelection(null);
    if (target) onRecordChange?.(null);
    setPageDirty(false);
  }
  function addPeriod(entry: ScheduleEntry) {
    if (!canAddPeriod(entry)) return;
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
      ...(entry.jobId && entry.externalJobId
        ? {
            job: {
              id: entry.jobId,
              entityId: entry.entityId,
              label: jobLabel(entry) ?? entry.externalJobId,
              customerName: entry.customerName,
              description: entry.description,
              siteAddress: entry.siteAddress,
              contactDetails: entry.contactDetails,
              schedulingStatus: "Scheduled",
            },
          }
        : {}),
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
    setPreview(null);
    onRecordChange?.(entry.id, entry.entityId);
    setSelection({ id: entry.id, entry, day: localInput(entry.startsAt).slice(0, 10) });
    setNotice("");
  }
  function create(
    date = day,
    employeeId?: string,
    job?: ScheduleChoice,
    exactStart?: string,
    exactEnd?: string,
    dayChosen = true,
  ) {
    requestDrop.current?.abort();
    setPreview(null);
    const startsAt = exactStart ?? wallInstant(`${date}T08:00`);
    setSelection({
      id: crypto.randomUUID(),
      day: date,
      employeeId: employeeId ?? defaultEmployee,
      entityId: entityFilter || undefined,
      job,
      dayChosen,
      startsAt,
      endsAt: exactEnd ?? new Date(Date.parse(startsAt) + 3600000).toISOString(),
    });
    setNotice("");
  }
  function drop(event: React.DragEvent, date: string, employee?: string, pointer?: string | null) {
    event.preventDefault();
    const requestPayload = event.dataTransfer.getData("application/x-schedule-request");
    if (requestPayload) {
      if (selection) {
        setNotice("Finish or close the current schedule before scheduling a request.");
        return;
      }
      if (pointer === null) {
        setNotice(DST_NOTICE);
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
        const startsAt = pointer
          ? snap(Date.parse(pointer), "floor")
          : wallInstant(`${date}T08:00`);
        void api.serviceRequests
          .get(value.id, controller.signal)
          .then((detail) => {
            if (controller.signal.aborted) return;
            const s = detail.summary;
            if (s.entityId !== expectedEntity) throw new Error("Entity changed");
            setSelection({
              id: crypto.randomUUID(),
              day: date,
              employeeId: employee ?? defaultEmployee,
              startsAt,
              endsAt: new Date(Date.parse(startsAt) + 3600000).toISOString(),
              booking: requestBooking(detail),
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
    const resizeId = event.dataTransfer.getData(RESIZE_DRAG);
    const id = resizeId || event.dataTransfer.getData(ENTRY_DRAG);
    if (id) {
      const entry = entries.find((e) => e.id === id);
      if (!entry || !canEdit(profile, entry, serviceManagerEntityIds)) return;
      if (pointer === null) {
        setNotice(DST_NOTICE);
        return;
      }
      if (resizeId && pointer === undefined) return;
      let startsAt = entry.startsAt;
      let endsAt: string;
      if (resizeId) {
        // The end follows the 15-minute block under the pointer.
        endsAt = new Date(Date.parse(snap(Date.parse(pointer!), "floor")) + QUARTER).toISOString();
      } else {
        try {
          const grab = Number(event.dataTransfer.getData(OFFSET_DRAG)) || 0;
          // A time grid drop keeps the grabbed point under the pointer; a date-only drop keeps the time of day.
          startsAt = pointer
            ? snap(Date.parse(pointer) - grab, "round")
            : wallInstant(`${date}T${localInput(entry.startsAt).slice(11)}`);
        } catch {
          setNotice(DST_NOTICE);
          return;
        }
        endsAt = new Date(
          Date.parse(startsAt) + Date.parse(entry.endsAt) - Date.parse(entry.startsAt),
        ).toISOString();
      }
      if (Date.parse(endsAt) <= Date.parse(startsAt)) {
        setNotice("Choose an end after the entry's start.");
        return;
      }
      setPreview(null);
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
      ) {
        if (pointer === null) {
          setNotice(DST_NOTICE);
          return;
        }
        create(
          date,
          employee,
          value as ScheduleChoice,
          pointer ? snap(Date.parse(pointer), "floor") : undefined,
        );
      }
    } catch {
      /* Ignore unrelated drag payloads. */
    }
  }
  // Stable callbacks for memoised views; they always run the latest handlers.
  const handlers = useRef({ create, drop, open });
  useLayoutEffect(() => {
    handlers.current = { create, drop, open };
  });
  const actions = useMemo<CalendarActions>(
    () => ({
      onCreate: (date, employee, start, end) =>
        !readOnly && handlers.current.create(date, employee, undefined, start, end),
      onDrop: (event, date, employee, pointer) =>
        !readOnly && handlers.current.drop(event, date, employee, pointer),
      onOpen: (entry, anchor) => setPreview({ kind: "entry", entry, anchor }),
      onOverflow: (list, anchor) => setPreview({ kind: "list", entries: list, anchor }),
      onDay: (date) => {
        setDay(date);
        setView("Day");
      },
    }),
    // eslint-disable-next-line react-hooks/exhaustive-deps -- handlers are read through the ref
    [readOnly],
  );
  const previewRef = useRef(preview);
  useLayoutEffect(() => {
    previewRef.current = preview;
  });
  const closePreview = useCallback((restoreFocus: boolean) => {
    const current = previewRef.current;
    setPreview(null);
    if (restoreFocus && current?.anchor.isConnected) current.anchor.focus();
  }, []);
  function step(direction: number) {
    setDay((current) => navigateDate(current, view, direction));
    setPreview(null);
  }
  // SCHED-CAL-10: swipe between periods on touch, unless the grid itself scrolls sideways.
  const swipe = useRef<{ x: number; y: number; scrolls: boolean } | null>(null);
  function touchStart(event: TouchEvent<HTMLDivElement>) {
    const touch = event.touches[0];
    if (!touch || event.touches.length > 1) return;
    const scroller = (event.target as HTMLElement).closest(".cal-scroll");
    swipe.current = {
      x: touch.clientX,
      y: touch.clientY,
      scrolls: !!scroller && scroller.scrollWidth > scroller.clientWidth + 1,
    };
  }
  function touchEnd(event: TouchEvent<HTMLDivElement>) {
    const start = swipe.current;
    swipe.current = null;
    const touch = event.changedTouches[0];
    if (!start || !touch || start.scrolls) return;
    const dx = touch.clientX - start.x;
    const dy = touch.clientY - start.y;
    if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5) step(dx < 0 ? 1 : -1);
  }
  const filterCount = [entityFilter, mode !== "all", type, showCancelled].filter(Boolean).length;
  function saved(message?: string) {
    const editing = !!selection?.entry;
    setSelection(null);
    setPageDirty(false);
    resource.revalidate();
    setQueueRevision((value) => value + 1);
    setNotice(
      message ??
        `${editing ? "Changes saved" : "Schedule updated"}. Check each operational entry for its separate vWork sync status.`,
    );
    return newButton.current;
  }
  const entitySelect = (label: string) => (
    <label className="cal-field">
      <span>{label}</span>
      <select value={entityFilter} onChange={(e) => setEntityFilter(e.target.value)}>
        <option value="">All entities</option>
        {entities.map((e) => (
          <option key={e.id} value={e.id}>
            {e.displayName}
          </option>
        ))}
      </select>
    </label>
  );
  const employeeFilter = (
    <>
      <EmployeeFilter
        people={people}
        mode={mode}
        shownIds={shownIds}
        meAvailable={meAvailable}
        onChange={(employeeMode, selectedEmployeeIds) =>
          updatePreferences({ employeeMode, selectedEmployeeIds })
        }
      />
      <ul className="cal-entity-legend" aria-label="Entity colours">
        {entities.map((e) => (
          <li key={e.id}>
            <span
              className="cal-entity-swatch"
              style={{ background: (colours.get(e.id) ?? NEUTRAL_COLOUR).solid }}
              aria-hidden="true"
            />
            {e.displayName}
          </li>
        ))}
      </ul>
    </>
  );
  const hourOptions = (from: number, to: number) =>
    Array.from({ length: to - from + 1 }, (_, i) => from + i).map((hour) => (
      <option key={hour} value={hour}>
        {`${String(hour).padStart(2, "0")}:00`}
      </option>
    ));
  const tools = {
    filtersOpen,
    filterCount,
    onFilters: () => setFiltersOpen(!filtersOpen),
    jobsOpen,
    onJobs: () => setJobsOpen(!jobsOpen),
    refreshing: resource.status === "refreshing",
    onRefresh: refreshAll,
    hideJobs: readOnly,
  };
  const visibleCount = shownEntries.filter(ctx.isVisible).length;
  const createButton = (
    <Button
      ref={newButton}
      variant="primary"
      className={mobile ? "cal-fab" : undefined}
      onClick={() => create(day, undefined, undefined, undefined, undefined, false)}
    >
      <span aria-hidden="true">+</span> New schedule
    </Button>
  );
  const queueContents = (
    <div id="schedule-jobs" className="schedule-queue-content">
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
      <h3>Unscheduled jobs</h3>
      <ScheduleSearch
        key={entityFilter}
        api={api}
        entityId={entityFilter}
        type="JOBS"
        queue
        entities={entities}
        revision={queueRevision}
        onChoose={(job) => {
          if (mobile) setJobsOpen(false);
          create(day, undefined, job);
        }}
      />
      <ScheduleRequestQueue
        key={`requests-${profile.subject}-${profile.role}-${accessKey}-${entityFilter}`}
        api={api}
        entityId={entityFilter}
        revision={queueRevision}
        onAccessDenied={onAccessDenied}
        onChoose={(request) => {
          if (mobile) setJobsOpen(false);
          requestDrop.current?.abort();
          setPreview(null);
          setSelection({
            id: crypto.randomUUID(),
            day: bookingDay(request.preferredDate),
            dayChosen: false,
            booking: request,
          });
          setNotice("");
        }}
      />
      <p className="supporting">
        For another day on a scheduled job, open it in the calendar and choose Add another work
        period.
      </p>
    </div>
  );
  return (
    <section className="scheduling-workspace" aria-labelledby="scheduling-heading">
      <PageHeader
        title="Scheduling"
        headingId="scheduling-heading"
        context="Shared commitments across authorised entities · Pacific/Auckland"
        actions={mobile || readOnly ? undefined : createButton}
      />
      <CalendarToolbar
        day={day}
        view={view}
        label={rangeLabel(day, view)}
        mobile={mobile}
        onDay={(value) => {
          setDay(value);
          setPreview(null);
        }}
        onStep={step}
        onView={(value) => {
          setView(value);
          setPreview(null);
        }}
        tools={tools}
      />
      {mobile ? null : (
        <div className="cal-filterbar">
          {entitySelect("Entity")}
          {employeeFilter}
          <CalendarTools {...tools} />
        </div>
      )}
      {filtersOpen ? (
        <div id="schedule-filters" className="schedule-filters cal-filters">
          {mobile ? (
            <>
              {entitySelect("Entity filter")}
              {employeeFilter}
            </>
          ) : null}
          <label className="cal-field">
            <span>Activity filter</span>
            <select value={type} onChange={(e) => setType(e.target.value)}>
              <option value="">All activities</option>
              <option value="QUOTING">Quoting appointments</option>
              <option value="BREAKDOWN">Breakdown</option>
              <option value="MAINTENANCE">Maintenance</option>
              <option value="SUPPLY_INSTALLATION">Supply and installation</option>
              <option value="OPERATIONAL">All jobs</option>
            </select>
          </label>
          <label className="cal-field">
            <span>Working day starts</span>
            <select
              value={preferences.workStartHour}
              onChange={(e) => {
                const start = Number(e.target.value);
                updatePreferences({
                  workStartHour: start,
                  workEndHour: Math.max(preferences.workEndHour, start + 1),
                });
              }}
            >
              {hourOptions(0, 23)}
            </select>
          </label>
          <label className="cal-field">
            <span>Working day ends</span>
            <select
              value={preferences.workEndHour}
              onChange={(e) => {
                const end = Number(e.target.value);
                updatePreferences({
                  workEndHour: end,
                  workStartHour: Math.min(preferences.workStartHour, end - 1),
                });
              }}
            >
              {hourOptions(1, 24)}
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
          <Button
            variant="tertiary"
            onClick={() => {
              updatePreferences({ entityId: "", employeeMode: "all", selectedEmployeeIds: [] });
              setType("");
              setCancelled(false);
            }}
          >
            Clear filters
          </Button>
        </div>
      ) : null}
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
        <div
          className="schedule-calendar-pane cal-pane"
          aria-busy={resource.status === "refreshing"}
          onTouchStart={mobile ? touchStart : undefined}
          onTouchEnd={mobile ? touchEnd : undefined}
        >
          {mobile && (view === "Day" || view === "Team") ? (
            <DateStrip
              day={day}
              onDay={(value) => {
                setDay(value);
                setPreview(null);
              }}
            />
          ) : null}
          <p className="cal-summary">
            {visibleCount} commitments
            {entityFilter || type ? " · Filters applied; other commitments appear as Busy" : ""}
          </p>
          {resource.status === "loading" && !cachedRoster ? (
            <div className="cal-skeleton" aria-hidden="true" />
          ) : null}
          {resource.status === "loading" ? <Loading label="Loading local schedules…" /> : null}
          {resource.error ? (
            <Failure error={resource.error} onRetry={resource.refresh} label="Retry calendar" />
          ) : null}
          {data?.truncated ? (
            <p role="alert">
              This range exceeds 2,000 entries. Choose a smaller date range. Conflict checks still
              include all commitments.
            </p>
          ) : null}
          {data || (cachedRoster && !resource.error) ? (
            <ScheduleCalendar
              day={day}
              view={view}
              people={shownPeople}
              entries={shownEntries}
              ctx={ctx}
              actions={actions}
              workStartHour={preferences.workStartHour}
              workEndHour={preferences.workEndHour}
              mobile={mobile}
              allowDrag={allowDrag}
            />
          ) : null}
          <details className="schedule-sync-help cal-help">
            <summary>Calendar help and vWork synchronisation</summary>
            <ul className="schedule-legend">
              <li className="quoting">Q · Quoting appointment</li>
              <li className="operational">
                J · Job: breakdown, maintenance, or supply and installation
              </li>
              <li className="busy">Busy · Commitment hidden by a filter</li>
            </ul>
            <p>
              Select an empty slot to schedule, or drag across slots to choose a duration. Empty
              slots mean no recorded commitment, not confirmed availability. Select a card for its
              details; dragging or resizing opens the schedule form for confirmation.
            </p>
            <p>
              Keyboard: use the arrow keys to move between time slots and days, Home/End for the
              start or end of the day, and Enter to schedule.
            </p>
            <p>
              Operational allocation is saved locally. Independent work periods require a verified
              vWork mapping; failed entries have not been sent. Open an entry for its sync status
              and next steps.
            </p>
          </details>
        </div>
        {jobsOpen && !mobile && !readOnly ? (
          <aside className="schedule-queue" aria-labelledby="schedule-queue-heading">
            <h2 id="schedule-queue-heading">Unscheduled work</h2>
            {queueContents}
          </aside>
        ) : null}
      </div>
      {jobsOpen && mobile && !readOnly ? (
        <Modal
          title="Unscheduled work"
          className="schedule-work-sheet"
          onClose={() => setJobsOpen(false)}
        >
          <Button onClick={() => setJobsOpen(false)}>Close</Button>
          {queueContents}
        </Modal>
      ) : null}
      {mobile && !readOnly ? createButton : null}
      {preview ? (
        <EventPreview
          preview={preview}
          ctx={ctx}
          sheet={mobile}
          canEdit={(entry) => !readOnly && canEdit(profile, entry, serviceManagerEntityIds)}
          readOnly={readOnly}
          onDetails={(entry) => {
            // The form returns focus to the card that opened the preview.
            if (preview.anchor.isConnected) preview.anchor.focus();
            open(entry);
          }}
          onAddPeriod={(entry) => {
            if (preview.anchor.isConnected) preview.anchor.focus();
            setPreview(null);
            addPeriod(entry);
          }}
          onPick={(entry) => setPreview({ kind: "entry", entry, anchor: preview.anchor })}
          onClose={closePreview}
        />
      ) : null}
      {/* A visit booked from a request waits for the staff list, so the default employee is selected. */}
      {!readOnly && selection && (!selection.booking || data) ? (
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
          serviceManagerEntityIds={serviceManagerEntityIds}
          canPrepareQuote={canPrepareQuote}
        />
      ) : null}
    </section>
  );
}

/** Auckland offsets are whole hours, so snapping the instant also snaps local time to 15 minutes. */
function snap(ms: number, mode: "floor" | "round"): string {
  return new Date(
    (mode === "floor" ? Math.floor(ms / QUARTER) : Math.round(ms / QUARTER)) * QUARTER,
  ).toISOString();
}
