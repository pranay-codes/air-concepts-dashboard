import { Button, Link, recordPath } from "../ui/Action";
import { useCallback, useContext, useEffect, useId, useRef, useState, type ReactNode } from "react";
import { Modal } from "../ui/Modal";
import { apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import type { Entity, Profile } from "../api/contracts";
import { useResource } from "../api/useResource";
import type {
  ScheduleChoice,
  ScheduleConflict,
  ScheduleDraft,
  ScheduleEmployee,
  ScheduleEntry,
  ScheduleContactDetails,
  ScheduleVworkTemplate,
} from "./contracts";
import { jobLabel } from "./contracts";
import {
  activityLabel,
  activityOf,
  activityTypes,
  bookable,
  bookingProblem,
  canAddPeriod,
  typeLabel,
  type ActivityType,
} from "./jobTypes";
import {
  businessDate,
  canEdit,
  dateLabel,
  localInput,
  managesUpcoming,
  timeLabel,
  wallInstant,
} from "./calendarModel";
import { RequestNavigationContext, type RequestBooking } from "../servicerequests/navigation";
import { outcomeLabels } from "../servicerequests/text";
import { assessmentProblem, chosenTemplate, emptyAssessment, VisitOutcome } from "./VisitOutcome";
import {
  CompleteVisitDialog,
  completionEffect,
  ScheduleActionDialog,
} from "./ScheduleActionDialog";
import { VisitQuoteDetails } from "./VisitQuoteDetails";
import { toDrafts } from "../quotes/lines";
import {
  commitmentRanges,
  durationLabel,
  moveStart,
  nextPeriod,
  overlapsByEmployee,
  periodFromInstants,
  resolvePeriod,
  startsInPast,
  tryResolvePeriod,
} from "./scheduleFormModel";
import { ScheduleSearch } from "./ScheduleSearch";
import { ScheduleContactPicker } from "./ScheduleContactPicker";
import { ScheduleRequestPicker } from "./ScheduleRequestPicker";
import { ScheduleLookup } from "./ScheduleLookup";
import { SchedulePeriods } from "./SchedulePeriods";
import { ScheduleWorkers } from "./ScheduleWorkers";
import "./scheduleForm.css";

export type ScheduleSelection = {
  id: string;
  entry?: ScheduleEntry;
  day: string;
  employeeId?: string;
  entityId?: string;
  job?: ScheduleChoice;
  startsAt?: string;
  endsAt?: string;
  /** An existing work period whose visit details a further period for the same job reuses. */
  from?: ScheduleEntry;
  /** The service request a new assessment appointment is for (SR-FR-12). */
  booking?: RequestBooking;
  /** False when the day is only the calendar's current one, so a request's preferred date may replace it. */
  dayChosen?: boolean;
};

const recorded = (value: string | null | undefined) =>
  !value || value === "Not recorded in local job" ? "" : value;
const linkMessage = "Link a service request or a contact.";
const statusName = (value: string) =>
  value.charAt(0) + value.slice(1).toLowerCase().replaceAll("_", " ");

function Field({
  label,
  error,
  children,
}: {
  label: string;
  error?: string;
  children(props: {
    id: string;
    "aria-invalid": true | undefined;
    "aria-describedby": string | undefined;
  }): ReactNode;
}) {
  const id = useId();
  return (
    <div className="schedule-field">
      <label htmlFor={id}>{label}</label>
      {children({
        id,
        "aria-invalid": error ? true : undefined,
        "aria-describedby": error ? `${id}-error` : undefined,
      })}
      {error ? (
        <p id={`${id}-error`} className="schedule-field-error">
          {error}
        </p>
      ) : null}
    </div>
  );
}

function TypeChoice({
  value,
  options,
  disabled,
  onChange,
}: {
  value: ActivityType;
  options: ActivityType[];
  disabled: boolean;
  onChange(value: ActivityType): void;
}) {
  return (
    <fieldset className="schedule-kind" disabled={disabled}>
      <legend>Activity type</legend>
      {options.map((option) => (
        <label key={option}>
          <input
            type="radio"
            name="schedule-kind"
            checked={value === option}
            onChange={() => onChange(option)}
          />
          <span>{typeLabel(option)}</span>
        </label>
      ))}
    </fieldset>
  );
}

/** DEF-006: what happened when the job's first work period was sent to vWork. */
export function syncMessage(status: string, error: string | null): string {
  if (status === "SYNCED") return "vWork: planned start and duration updated on the job.";
  if (status === "PENDING") return "vWork: sending the planned start to the job.";
  switch (error) {
    case "VWORK_MULTIPLE_WORKERS":
      return "Time sent. Multiple employees are scheduled. Assign the worker in vWork.";
    case "VWORK_WORKER_REQUIRED":
      return "Time sent. Ask a Director to map the employee in Settings, then save this period again.";
    case "VWORK_WORKER_GROUP":
      return "Check the worker ID in Settings and membership of the job’s vWork group, then save again.";
    case "VWORK_WORKER_UNCONFIRMED":
      return "vWork did not confirm the worker and time. Check the job before retrying.";
    case "VWORK_LATER_PERIOD_NOT_SENT":
      return "vWork: only the job's first work period is sent to vWork. Add this later period in vWork if it is needed there.";
    case "VWORK_JOB_CLOSED":
      return "vWork: not sent, because the job is completed or deleted in vWork.";
    case "VWORK_JOB_OWNERSHIP_CHANGED":
      return "vWork: not sent, because the job no longer belongs to this entity's vWork group. Check the job in vWork.";
    case "VWORK_JOB_OTHER_ENVIRONMENT":
      return "vWork: not sent, because the job belongs to the other environment (Test or Live).";
    case "VWORK_SCHEDULE_REJECTED":
      return "vWork: the job's planned start was not updated; vWork rejected the change. Check the job in vWork.";
    case "VWORK_SCHEDULING_UNSUPPORTED":
      return "vWork: saved in the dashboard only. Schedule this work period manually in vWork; it has not been sent.";
    default:
      return "vWork: the job's planned start was not updated because vWork could not be reached. Save the period again to retry, or update it in vWork.";
  }
}

export function ScheduleForm({
  api,
  profile,
  entities,
  employees,
  knownEntries = [],
  selection,
  onClose,
  onSaved,
  onPartialSave,
  onAddPeriod,
  onAccessDenied,
  onDirty,
  onOpenJob,
  serviceManagerEntityIds,
  canPrepareQuote = true,
}: {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  employees: ScheduleEmployee[];
  /** Entries already on screen, used to default a job to the worker it already has. */
  knownEntries?: ScheduleEntry[];
  selection: ScheduleSelection;
  canPrepareQuote?: boolean;
  onClose(): void;
  /** `notice` replaces the page's default confirmation, as when a visit is completed. */
  onSaved(notice?: string): HTMLElement | null | void;
  /** Some, but not all, work periods were saved and the form stays open. */
  onPartialSave?(): void;
  onAddPeriod?(entry: ScheduleEntry): void;
  onAccessDenied(): void;
  onDirty(value: boolean): void;
  onOpenJob(entity: string, external: string): void;
  /** Entities for which the user is the designated Service Manager. */
  serviceManagerEntityIds?: string[];
}) {
  const entry = selection.entry;
  const source = entry ?? selection.from;
  const booking = entry ? undefined : selection.booking;
  const requestNavigation = useContext(RequestNavigationContext);
  const workerOfJob = (jobId: string) =>
    knownEntries.find(
      (other) => other.jobId === jobId && other.status !== "CANCELLED" && other.id !== selection.id,
    )?.employeeIds[0];

  const [entityId, setEntity] = useState(
    entry?.entityId ??
      booking?.entityId ??
      selection.job?.entityId ??
      selection.entityId ??
      entities[0]?.id ??
      "",
  );
  // FR-01: a further day keeps its booking's type; a job chosen elsewhere is quoted supply and installation work.
  const [type, setType] = useState<ActivityType>(() =>
    source ? activityOf(source) : selection.job ? "SUPPLY_INSTALLATION" : "QUOTING",
  );
  const [job, setJob] = useState<ScheduleChoice | null>(selection.job ?? null);
  const [customer, setCustomer] = useState(source?.customerName ?? booking?.customerName ?? "");
  const [contact, setContact] = useState(
    booking?.contactDetails ?? recorded(source?.contactDetails),
  );
  const [site, setSite] = useState(booking?.siteAddress ?? recorded(source?.siteAddress));
  const [linkedContact, setLinkedContact] = useState<{ id: string; name: string } | null>(
    source?.xeroContactId
      ? { id: source.xeroContactId, name: source.xeroContactName ?? "Linked contact" }
      : (booking?.contact ?? null),
  );
  // The service request a new quoting appointment is for; it holds the customer, contact and site (SR-FR-12).
  const [linkedRequest, setLinkedRequest] = useState<{ id: string; reference: string } | null>(
    booking
      ? { id: booking.requestId, reference: booking.reference }
      : source?.serviceRequestId
        ? {
            id: source.serviceRequestId,
            reference: source.serviceRequestReference ?? "",
          }
        : null,
  );
  const [postalAddress, setPostalAddress] = useState("");
  const [contactBusy, setContactBusy] = useState(false);
  const [description, setDescription] = useState(source?.description ?? booking?.description ?? "");
  const [assessment, setAssessment] = useState(emptyAssessment);
  const [assessmentChecked, setAssessmentChecked] = useState(false);
  // DEF-005: the entity's vWork templates, offered as the job type for a visit that needs a quote.
  const [loadedJobTypes, setJobTypes] = useState<ScheduleVworkTemplate[] | null>(null);
  const [jobTypesOwner, setJobTypesOwner] = useState<string | null>(null);
  const [jobTypesFailed, setJobTypesFailed] = useState(false);
  const [jobTypesAttempt, setJobTypesAttempt] = useState(0);
  const jobTypesFor =
    entry?.serviceRequestId && entry.kind === "QUOTING" && entry.status === "SCHEDULED"
      ? entry.entityId
      : null;
  const jobTypes = jobTypesOwner === jobTypesFor ? loadedJobTypes : null;
  useEffect(() => {
    if (!jobTypesFor) return;
    const controller = new AbortController();
    Promise.resolve()
      .then(() => api.scheduleVworkTemplates(jobTypesFor, controller.signal))
      .then((templates) => {
        if (!controller.signal.aborted) {
          setJobTypesOwner(jobTypesFor);
          setJobTypesFailed(false);
          setJobTypes(templates);
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setJobTypesOwner(jobTypesFor);
          setJobTypes(null);
          setJobTypesFailed(true);
        }
      });
    return () => controller.abort();
  }, [api, jobTypesFor, jobTypesAttempt]);
  const [notes, setNotes] = useState(entry?.notes ?? "");
  const [periods, setPeriods] = useState(() => {
    const startsAt = selection.startsAt ?? entry?.startsAt ?? wallInstant(`${selection.day}T08:00`);
    const endsAt = selection.endsAt ?? entry?.endsAt ?? wallInstant(`${selection.day}T09:00`);
    return [periodFromInstants(selection.id, startsAt, endsAt)];
  });
  const [timeChosen, setTimeChosen] = useState(selection.dayChosen !== false);
  const [savedIds, setSavedIds] = useState<string[]>([]);
  const [employeeIds, setEmployees] = useState(
    () =>
      entry?.employeeIds ??
      [
        (selection.job ? workerOfJob(selection.job.id) : undefined) ??
          selection.employeeId ??
          (employees.some((person) => person.id === profile.subject && person.active)
            ? profile.subject
            : employees.find((person) => person.active)?.id),
      ].filter((id): id is string => !!id),
  );
  const [responsible, setResponsible] = useState(entry?.responsibleId ?? employeeIds[0] ?? "");
  const [submitted, setSubmitted] = useState(false);
  const [invalidAttempt, setInvalidAttempt] = useState(0);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  // The workflow action waiting for the user's explicit confirmation.
  const [confirming, setConfirming] = useState<"complete" | "cancel" | null>(null);
  const acting = useRef(false);
  const [edited, setEdited] = useState(
    !!entry &&
      ((selection.startsAt !== undefined && selection.startsAt !== entry.startsAt) ||
        (selection.endsAt !== undefined && selection.endsAt !== entry.endsAt)),
  );
  const [conflict, setConflict] = useState<{
    periodId: string;
    acknowledgement: string | null;
    items: ScheduleConflict[];
  } | null>(null);
  const [accepted, setAccepted] = useState(false);
  const saving = useRef(false);
  const form = useRef<HTMLFormElement>(null);
  const errorSummary = useRef<HTMLParagraphElement>(null);
  const [requestQuote, setRequestQuote] = useState<{ requestId: string; linked: boolean }>();
  const quoteLookup =
    entry?.status === "SCHEDULED" && assessment.outcome === "QUOTE_NEEDED"
      ? entry.serviceRequestId
      : null;
  useEffect(() => {
    if (!quoteLookup) return;
    const abort = new AbortController();
    const load = async () => {
      const detail = await api.serviceRequests!.get(quoteLookup, abort.signal);
      // The same quotes that stop a completed visit drafting another one (QV-05).
      const linked = detail.quotes.some(
        (quote) => !quote.removed && !["DELETED", "DECLINED"].includes(quote.xeroStatus ?? ""),
      );
      if (!abort.signal.aborted) setRequestQuote({ requestId: quoteLookup, linked });
    };
    // Without access to the request the guidance stays general; nothing else depends on this.
    load().catch(() => {});
    return () => abort.abort();
  }, [api, quoteLookup]);
  const quoteLinked =
    requestQuote && requestQuote.requestId === entry?.serviceRequestId
      ? requestQuote.linked
      : undefined;
  const editor = useRef<HTMLElement>(null);
  const startField = useRef<HTMLInputElement>(null);
  const jobField = useRef<HTMLInputElement>(null);
  const savedFocus = useRef<HTMLElement | null>(null);
  const getSavedFocus = useCallback(() => savedFocus.current, []);
  const conflictSummary = useRef<HTMLElement>(null);

  useEffect(() => {
    if (error) (conflict ? conflictSummary.current : errorSummary.current)?.focus();
  }, [error, conflict]);
  useEffect(() => {
    if (invalidAttempt)
      (
        form.current?.querySelector<HTMLElement>(
          'input[aria-invalid="true"], textarea[aria-invalid="true"]',
        ) ?? form.current?.querySelector<HTMLElement>("[data-link-target] input")
      )?.focus();
  }, [invalidAttempt]);
  useEffect(() => {
    if (busy) editor.current?.focus();
  }, [busy]);
  useEffect(() => () => onDirty(false), [onDirty]);

  const editable = !entry || canEdit(profile, entry, serviceManagerEntityIds);
  const workflow =
    entry?.kind === "QUOTING" &&
    (profile.role !== "STANDARD_USER" ||
      entry.responsibleId === profile.subject ||
      managesUpcoming(entry, serviceManagerEntityIds));
  const operational = type !== "QUOTING";
  // Breakdown and maintenance work takes its details from the service request, until and after its vWork job exists.
  const fromRequest = bookable(type);
  const problem = entry ? bookingProblem(entry) : null;
  const typeEditable =
    !!entry?.bookingId && !entry.jobId && ["QUEUED", "FAILED"].includes(entry.bookingStatus ?? "");
  const multiplePeriods = operational && !entry;
  const shownPeriods = multiplePeriods ? periods : periods.slice(0, 1);
  const pendingPeriods = shownPeriods.filter((period) => !savedIds.includes(period.id));
  // Once a period exists the remaining ones must share its entity, job and worker.
  const locked = savedIds.length > 0;
  const assigned = employeeIds;
  const responsibleId = assigned.includes(responsible) ? responsible : (assigned[0] ?? "");
  const jobId = entry?.jobId ?? job?.id;
  // FR-01: every request-linked activity shows the request's details, which are corrected on the request itself.
  const requestDetails = !!linkedRequest && (!operational || (fromRequest && !jobId));

  const resolved = pendingPeriods
    .map(tryResolvePeriod)
    .filter((value): value is { startsAt: string; endsAt: string } => !!value);
  // A template string, so the React compiler can treat the dependency as an immutable primitive.
  const ranges = `${commitmentRanges(resolved)}`;
  const loadCommitments = useCallback(
    async (signal: AbortSignal) => {
      try {
        const results = await Promise.all(
          ranges.split(",").map((range) => {
            const [from = "", to = ""] = range.split("/");
            return api.scheduleCalendar(from, to, signal);
          }),
        );
        return [
          ...new Map(results.flatMap((result) => result.entries).map((e) => [e.id, e])).values(),
        ];
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, ranges, onAccessDenied],
  );
  const commitments = useResource(
    JSON.stringify(["schedule-availability", profile.subject, ranges]),
    loadCommitments,
    editable && resolved.length > 0,
  );
  const overlaps = commitments.data
    ? overlapsByEmployee(
        commitments.data,
        resolved,
        new Set([selection.id, ...shownPeriods.map((period) => period.id)]),
      )
    : null;

  function problems(): Record<string, string> {
    const found: Record<string, string> = {};
    if (!operational) {
      if (requestDetails) {
        const missing = Object.entries({
          "customer name": customer,
          "contact details": contact,
          "site address": site,
          "issue description": description,
        })
          .filter(([, value]) => !value.trim())
          .map(([name]) => name);
        if (missing.length)
          found.details = `Add the ${missing.join(", ")} to the service request before scheduling.`;
      } else {
        if (!customer.trim()) found.customer = "Enter the customer name.";
        if (!description.trim()) found.description = "Enter the appointment description.";
        if (!contact.trim()) found.contact = "Enter the contact details.";
        if (!site.trim()) found.site = "Enter the site address.";
      }
      if (!entry && !linkedRequest && !linkedContact) found.link = linkMessage;
    } else if (fromRequest) {
      if (!entry && !jobId && !linkedRequest)
        found.link = "Choose the service request for this work.";
    } else if (!jobId) found.job = "Choose an existing vWork job.";
    if (!assigned.length) found.employees = "Choose at least one employee.";
    for (const period of pendingPeriods) {
      try {
        const { startsAt } = resolvePeriod(period);
        if (profile.role === "STANDARD_USER" && startsInPast(startsAt))
          found[period.id] =
            "Past or already-started schedules require a Director or Financial Admin.";
      } catch (e) {
        found[period.id] = e instanceof Error ? e.message : "Check the date and times.";
      }
    }
    return found;
  }
  const errors = submitted && editable ? problems() : {};
  const errorCount = Object.keys(errors).length;

  function changed() {
    setEdited(true);
    onDirty(true);
    setError("");
    setConflict(null);
    setAccepted(false);
  }
  function chooseContact(details: ScheduleContactDetails) {
    if (details.entityId !== entityId) return;
    setLinkedContact({ id: details.id, name: details.name });
    setContact(details.contactDetails);
    setSite(details.streetAddress);
    setPostalAddress(details.postalAddress);
    if (!operational) setCustomer(details.name);
    changed();
  }
  function chooseRequest(value: RequestBooking) {
    if (value.entityId !== entityId) return;
    setLinkedRequest({ id: value.requestId, reference: value.reference });
    setLinkedContact(value.contact);
    setCustomer(value.customerName);
    setContact(value.contactDetails);
    setSite(value.siteAddress);
    setDescription(value.description);
    setPostalAddress("");
    // The customer's preferred date never replaces a day the user picked.
    if (!timeChosen && value.preferredDate && value.preferredDate >= businessDate())
      setPeriods((all) => all.map((p) => moveStart(p, value.preferredDate!, p.startTime)));
    changed();
  }
  function unlinkRequest() {
    // What the request filled in goes with it; the details are re-entered through a contact or another request.
    setLinkedRequest(null);
    setLinkedContact(null);
    setCustomer("");
    setContact("");
    setSite("");
    setDescription("");
    changed();
  }
  function chooseType(value: ActivityType) {
    setType(value);
    if (bookable(value)) setJob(null);
  }
  /** What to say after a save: a booking whose vWork job is missing is saved, but not finished. */
  function savedNotice(saved: ScheduleEntry | null): string | undefined {
    if (!saved?.bookingId) return undefined;
    const reason = bookingProblem(saved);
    return reason ? `Booking saved. ${reason}` : "Booking saved. Its vWork job has been created.";
  }
  async function createJob() {
    if (!entry || busy || acting.current) return;
    acting.current = true;
    setBusy(true);
    setError("");
    try {
      const result = await api.createScheduledVworkJob(entry.id);
      const reason = bookingProblem(result);
      if (reason) setError(reason);
      else {
        onDirty(false);
        savedFocus.current = onSaved("vWork job created.") ?? null;
      }
    } catch (e) {
      if (isAccessFailure(e)) onAccessDenied();
      setError(apiMessage(e));
    } finally {
      acting.current = false;
      setBusy(false);
    }
  }
  function chooseJob(value: ScheduleChoice) {
    changed();
    setJob(value);
    setLinkedContact(null);
    setLinkedRequest(null);
    setSite("");
    setContact("");
    const worker = workerOfJob(value.id);
    if (worker) setEmployees([worker]);
    setTimeout(() => startField.current?.focus(), 0);
  }
  /** What stops a visit being completed, or null. Shows the reason when `report` is set. */
  function completionBlock(report: boolean): string | null {
    if (!entry) return null;
    const fail = (message: string) => {
      if (report) setError(message);
      return message;
    };
    if (edited) return fail("Save your changes before completing this visit.");
    if (!entry.serviceRequestId) return null;
    if (report) setAssessmentChecked(true);
    const problem = assessmentProblem(assessment);
    if (problem) return fail(problem);
    if (
      assessment.outcome === "QUOTE_NEEDED" &&
      jobTypes?.length &&
      !chosenTemplate(assessment, jobTypes)
    )
      return fail("Choose a vWork job type before completing the visit.");
    if (
      assessment.outcome === "QUOTE_NEEDED" &&
      jobTypes === null &&
      !(jobTypesOwner === jobTypesFor && jobTypesFailed)
    )
      return fail("Wait for the vWork templates to finish loading.");
    return null;
  }
  function askToComplete() {
    if (!entry || busy || contactBusy) return;
    setError("");
    if (completionBlock(true)) return;
    setConfirming("complete");
  }
  async function action(name: "complete" | "quote" | "cancel", quote?: string) {
    if (!entry || busy || contactBusy || acting.current) return;
    if (edited) {
      setError("Save or discard your schedule edits before changing its workflow status.");
      setConfirming(null);
      return;
    }
    // A visit on a service request records what it found; other appointments complete as before.
    const records = name === "complete" && !!entry.serviceRequestId;
    if (name === "complete" && completionBlock(true)) {
      setConfirming(null);
      return;
    }
    acting.current = true;
    setBusy(true);
    setError("");
    try {
      if (records) {
        const { quoteLines = [], ...recorded } = assessment;
        const captured = assessment.outcome === "QUOTE_NEEDED" ? toDrafts(quoteLines) : [];
        await api.scheduleAction(entry.id, name, entry.version, quote, {
          ...recorded,
          findings: assessment.findings.trim(),
          vworkTemplateRef: chosenTemplate(assessment, jobTypes),
          ...(captured.length ? { quoteLines: captured } : {}),
        });
      } else await api.scheduleAction(entry.id, name, entry.version, quote);
      onDirty(false);
      setConfirming(null);
      savedFocus.current = onSaved(name === "complete" ? completionNotice() : undefined) ?? null;
    } catch (e) {
      setConfirming(null);
      if (isAccessFailure(e)) onAccessDenied();
      setError(apiMessage(e));
    } finally {
      acting.current = false;
      setBusy(false);
    }
  }
  /** The page notice after a completion, naming the next step. */
  function completionNotice(): string {
    if (!entry) return "";
    const { status, draftQuote } = completionEffect(entry, assessment, quoteLinked);
    return draftQuote
      ? "Visit completed. A draft quote is being created in Xero and will not be sent to the customer."
      : status === "Awaiting quote"
        ? "Visit completed. It is now awaiting a quote; link one from its details."
        : "Visit completed.";
  }
  /** Every further day of a breakdown or maintenance booking names the booking, so they share one vWork job. */
  function bookingOf(firstSaved: string | undefined): { bookingId?: string } {
    if (!fromRequest) return {};
    const id = source?.bookingId ?? (entry ? undefined : firstSaved);
    return id ? { bookingId: id } : {};
  }
  async function save(event: React.FormEvent) {
    event.preventDefault();
    if (saving.current || contactBusy) return;
    if (
      (assessment.outcome ||
        assessment.findings ||
        assessment.chargeable ||
        toDrafts(assessment.quoteLines ?? []).length > 0) &&
      !window.confirm(
        "Visit outcome details are only recorded when you mark the visit complete. Save the schedule and discard these details?",
      )
    )
      return;
    setError("");
    setSubmitted(true);
    if (Object.keys(problems()).length) {
      setInvalidAttempt((value) => value + 1);
      return;
    }
    saving.current = true;
    setBusy(true);
    const done = [...savedIds];
    let complete = false;
    let last: ScheduleEntry | null = null;
    try {
      // One request per work period, each with its own stable ID so that a retry cannot duplicate it.
      for (const period of pendingPeriods) {
        const body: ScheduleDraft = {
          entityId,
          kind: operational ? "OPERATIONAL" : "QUOTING",
          jobId: operational ? (jobId ?? null) : null,
          customerName: customer,
          contactDetails:
            operational && jobId ? recorded(entry?.contactDetails ?? job?.contactDetails) : contact,
          siteAddress:
            operational && jobId ? recorded(entry?.siteAddress ?? job?.siteAddress) : site,
          description,
          notes,
          ...resolvePeriod(period),
          employeeIds: assigned,
          responsibleId: operational ? null : responsibleId,
          version: entry?.version ?? -1,
          acknowledgement:
            accepted && conflict?.periodId === period.id ? conflict.acknowledgement : null,
          xeroContactId:
            operational && jobId ? (entry?.xeroContactId ?? null) : (linkedContact?.id ?? null),
          ...((!operational || (fromRequest && !jobId)) && linkedRequest
            ? { serviceRequestId: linkedRequest.id }
            : {}),
          ...(operational && type !== "OPERATIONAL" ? { jobType: type } : {}),
          ...bookingOf(done[0]),
        };
        const result = await api.saveSchedule(period.id, body);
        if (!result.saved) {
          setConflict({
            periodId: period.id,
            acknowledgement: result.acknowledgement,
            items: result.conflicts,
          });
          setAccepted(false);
          setError("Review the current conflicts and explicitly acknowledge them before saving.");
          return;
        }
        last = result.entry;
        done.push(period.id);
        setSavedIds([...done]);
        setConflict(null);
      }
      complete = true;
      onDirty(false);
      savedFocus.current = onSaved(savedNotice(last)) ?? null;
    } catch (e) {
      if (isAccessFailure(e)) onAccessDenied();
      setConflict(null);
      setError(e instanceof Error && !("code" in e) ? e.message : apiMessage(e));
    } finally {
      saving.current = false;
      setBusy(false);
      if (!complete && done.length > savedIds.length) onPartialSave?.();
    }
  }

  const frozen = busy || contactBusy;
  const only = resolved.length === 1 && shownPeriods.length === 1 ? resolved[0] : undefined;
  const total = resolved.reduce(
    (sum, period) => sum + Date.parse(period.endsAt) - Date.parse(period.startsAt),
    0,
  );
  const summary = only
    ? `${dateLabel(localInput(only.startsAt).slice(0, 10))}, ${timeLabel(only.startsAt)}–${timeLabel(only.endsAt)} · ${durationLabel(total)}`
    : shownPeriods.length > 1
      ? `${shownPeriods.length} work periods${savedIds.length ? ` · ${savedIds.length} saved` : ` · ${durationLabel(total)} total`}`
      : "";
  const saveLabel = locked
    ? pendingPeriods.length
      ? `Save remaining (${pendingPeriods.length})`
      : "Finish"
    : shownPeriods.length > 1
      ? `Save ${shownPeriods.length} work periods`
      : entry
        ? "Save changes"
        : "Save schedule";
  // With no service request, a new quoting appointment can only be linked through a contact.
  const contactRequired = !entry && !operational;
  const contactPicker =
    entityId && !linkedRequest ? (
      <ScheduleContactPicker
        key={entityId}
        api={api}
        entityId={entityId}
        label={contactRequired ? "Search Xero contacts" : undefined}
        selected={linkedContact}
        onChoose={chooseContact}
        onUnlink={() => {
          setLinkedContact(null);
          setPostalAddress("");
          changed();
        }}
        onAccessDenied={onAccessDenied}
        onResolving={setContactBusy}
      />
    ) : null;
  const visitFields = (
    <div className="schedule-fields">
      <Field label={`Contact details${operational ? " (optional)" : ""}`} error={errors.contact}>
        {(props) => (
          <textarea
            {...props}
            maxLength={2000}
            rows={3}
            value={contact}
            onChange={(e) => setContact(e.target.value)}
          />
        )}
      </Field>
      <div>
        <Field label={`Site address${operational ? " (optional)" : ""}`} error={errors.site}>
          {(props) => (
            <textarea
              {...props}
              maxLength={2000}
              rows={3}
              value={site}
              onChange={(e) => setSite(e.target.value)}
            />
          )}
        </Field>
        {postalAddress ? (
          <p className="supporting">
            Xero postal address: {postalAddress}. This has not been used as the site address.
          </p>
        ) : null}
      </div>
    </div>
  );

  return (
    <Modal
      title={entry ? "Schedule details" : "New schedule"}
      className="schedule-modal"
      returnFocusTo={getSavedFocus}
      onClose={() => {
        if (!frozen) onClose();
      }}
    >
      <section
        className="schedule-editor"
        ref={editor}
        tabIndex={-1}
        data-autofocus
        aria-label="Schedule fields"
      >
        <Button
          variant="icon"
          className="schedule-close"
          aria-label="Close schedule"
          onClick={onClose}
          disabled={frozen}
        >
          ×
        </Button>
        <form ref={form} noValidate onSubmit={(e) => void save(e)}>
          <div className="schedule-body">
            <p className="supporting">
              {entry
                ? `${entry.entityName} · ${activityLabel(entry)} · ${statusName(entry.status)}. `
                : ""}
              Pacific/Auckland time.{editable ? " Fields are required unless marked optional." : ""}
            </p>
            {booking ? <p>For service request {booking.reference}.</p> : null}
            {entry?.serviceRequestId ? (
              <p>
                Service request{" "}
                {requestNavigation ? (
                  <Link
                    href={recordPath("requests", entry.entityId, entry.serviceRequestId)}
                    onNavigate={() =>
                      requestNavigation.openRequest(entry.entityId, entry.serviceRequestId!)
                    }
                  >
                    {entry.serviceRequestReference}
                  </Link>
                ) : (
                  entry.serviceRequestReference
                )}
              </p>
            ) : null}
            {entry?.outcome ? (
              <p>
                Visit outcome: {outcomeLabels[entry.outcome] ?? statusName(entry.outcome)}
                {entry.chargeable ? " · Chargeable visit" : ""}
                {entry.findings ? `. ${entry.findings}` : ""}
              </p>
            ) : null}
            {entry?.outcome === "QUOTE_NEEDED" && entry.serviceRequestId ? (
              <VisitQuoteDetails
                api={api}
                entityId={entry.entityId}
                entryId={entry.id}
                onDirty={onDirty}
                onAccessDenied={onAccessDenied}
              />
            ) : null}
            {problem ? (
              <section className="schedule-sync-warning" aria-label="vWork job">
                <p role="status">{problem}</p>
                {editable ? (
                  <Button busy={busy} disabled={frozen || edited} onClick={() => void createJob()}>
                    Create vWork job
                  </Button>
                ) : null}
                {editable && edited ? (
                  <p className="supporting">Save your changes before creating the vWork job.</p>
                ) : null}
              </section>
            ) : entry?.syncStatus ? (
              <p
                role="status"
                className={entry.syncStatus === "SYNCED" ? "supporting" : "schedule-sync-warning"}
              >
                {syncMessage(entry.syncStatus, entry.syncError)}
              </p>
            ) : null}
            {error ? (
              <p role="alert" className="schedule-error" ref={errorSummary} tabIndex={-1}>
                {locked ? `${savedIds.length} of ${shownPeriods.length} work periods saved. ` : ""}
                {error}
              </p>
            ) : null}
            {errorCount ? (
              <p role="status" className="schedule-error">
                Check the highlighted {errorCount === 1 ? "field" : "fields"} before saving.
              </p>
            ) : null}
            {!editable ? (
              <p>
                Schedule times and assignments are read-only for your role or this terminal record.
              </p>
            ) : null}
            {entry?.quoteItemId && requestNavigation ? (
              <p>
                <Link
                  href={recordPath("jobs", entry.entityId, entry.quoteItemId)}
                  onNavigate={() => requestNavigation.openQuote(entry.entityId, entry.quoteItemId!)}
                >
                  View quote {entry.quoteNumber}
                </Link>
              </p>
            ) : null}
            {entry?.xeroQuoteId && profile.role !== "STANDARD_USER" ? (
              <p>
                <Link
                  href={`https://go.xero.com/app/quotes/edit/${encodeURIComponent(entry.xeroQuoteId)}`}
                  target="_blank"
                  rel="noreferrer"
                >
                  Open linked Xero quote {entry.quoteNumber}
                </Link>
              </p>
            ) : entry?.quoteNumber ? (
              // DEF-004: Standard Users have no Xero quote access, so the number is shown without a link.
              <p>Linked quote {entry.quoteNumber}</p>
            ) : null}

            <fieldset
              className="schedule-form-fields"
              disabled={!editable || frozen}
              onChange={(event) => {
                if (!(event.target instanceof HTMLInputElement && event.target.type === "search"))
                  changed();
              }}
            >
              <section aria-labelledby="schedule-activity-heading">
                <h3 id="schedule-activity-heading">Activity</h3>
                {!entry ? (
                  <div className="schedule-fields">
                    <label>
                      Entity
                      <select
                        value={entityId}
                        disabled={locked || !!booking}
                        onChange={(e) => {
                          setEntity(e.target.value);
                          setJob(null);
                          if (linkedContact || linkedRequest) {
                            setLinkedRequest(null);
                            setLinkedContact(null);
                            setContact("");
                            setSite("");
                            setPostalAddress("");
                            if (!operational) {
                              setCustomer("");
                              setDescription("");
                            }
                          }
                        }}
                      >
                        {entities.map((entity) => (
                          <option key={entity.id} value={entity.id}>
                            {entity.displayName}
                          </option>
                        ))}
                      </select>
                    </label>
                    <TypeChoice
                      value={type}
                      // Supply and installation is scheduled from the vWork job its accepted quote created.
                      options={
                        selection.from
                          ? [type]
                          : activityTypes.filter(
                              (value) => !booking || value !== "SUPPLY_INSTALLATION",
                            )
                      }
                      disabled={locked}
                      onChange={chooseType}
                    />
                  </div>
                ) : typeEditable ? (
                  <TypeChoice
                    value={type}
                    options={["BREAKDOWN", "MAINTENANCE"]}
                    disabled={false}
                    onChange={chooseType}
                  />
                ) : null}
                {operational && (!fromRequest || jobId) ? (
                  entry || job ? (
                    <div className="schedule-job">
                      <dl>
                        <div>
                          <dt>vWork job</dt>
                          <dd>{(entry ? jobLabel(entry) : job?.label) ?? "Not recorded"}</dd>
                        </div>
                        <div>
                          <dt>Customer</dt>
                          <dd>{entry?.customerName ?? job?.customerName ?? "Not recorded"}</dd>
                        </div>
                        <div className="wide">
                          <dt>Site address</dt>
                          <dd>
                            {recorded(entry?.siteAddress ?? job?.siteAddress) ||
                              "Not recorded. Check the job in vWork."}
                          </dd>
                        </div>
                        <div className="wide">
                          <dt>Contact</dt>
                          <dd>
                            {recorded(entry?.contactDetails ?? job?.contactDetails) ||
                              "Not recorded"}
                          </dd>
                        </div>
                        <div className="wide">
                          <dt>Description</dt>
                          <dd>{entry?.description ?? job?.description ?? "Not recorded"}</dd>
                        </div>
                      </dl>
                      {entry?.bookingId ? (
                        <p className="supporting">
                          The job type is fixed now that the vWork job exists. Make address changes
                          and cancellations in vWork too.
                        </p>
                      ) : null}
                      {entry ? (
                        <p className="supporting">
                          Operational job status:{" "}
                          {entry.jobStatus ? statusName(entry.jobStatus) : "Not recorded"}
                        </p>
                      ) : !locked ? (
                        <Button
                          variant="text"
                          onClick={() => {
                            setJob(null);
                            changed();
                            setTimeout(() => jobField.current?.focus(), 0);
                          }}
                        >
                          Change job
                        </Button>
                      ) : null}
                    </div>
                  ) : entityId ? (
                    <ScheduleLookup
                      key={entityId}
                      api={api}
                      entityId={entityId}
                      type="JOBS"
                      label="vWork job"
                      inputRef={jobField}
                      error={errors.job}
                      onChoose={chooseJob}
                      onAccessDenied={onAccessDenied}
                    />
                  ) : null
                ) : (
                  <>
                    {selection.from ? (
                      <p>Another day for service request {linkedRequest?.reference}.</p>
                    ) : !entry && entityId ? (
                      <section
                        className="schedule-link"
                        aria-label={fromRequest ? "Service request" : "Service request or contact"}
                        data-link-target
                      >
                        <ScheduleRequestPicker
                          key={entityId}
                          api={api}
                          entityId={entityId}
                          selected={linkedRequest}
                          onChoose={chooseRequest}
                          onUnlink={unlinkRequest}
                          onAccessDenied={onAccessDenied}
                          onResolving={setContactBusy}
                        />
                        {linkedRequest ? (
                          <p className="supporting">
                            {fromRequest
                              ? "Saving creates one vWork job for all the days booked here. "
                              : ""}
                            The customer, contact and site come from the request
                            {linkedContact ? ` and its Xero contact ${linkedContact.name}` : ""}.
                            Add anything extra in the notes.
                          </p>
                        ) : fromRequest ? (
                          <p className="supporting">
                            No quote is needed. Create the service request first if there is none.
                          </p>
                        ) : (
                          <>
                            {api.serviceRequests ? (
                              <p className="supporting">
                                No service request? Link a contact instead.
                              </p>
                            ) : null}
                            {contactPicker}
                          </>
                        )}
                        {errors.link ? (
                          <p className="schedule-field-error" id="schedule-link-error">
                            {errors.link}
                          </p>
                        ) : null}
                      </section>
                    ) : fromRequest ? null : (
                      contactPicker
                    )}
                    {fromRequest || requestDetails ? null : (
                      <div className="schedule-fields">
                        <Field label="Customer name" error={errors.customer}>
                          {(props) => (
                            <input
                              {...props}
                              maxLength={500}
                              value={customer}
                              onChange={(e) => setCustomer(e.target.value)}
                            />
                          )}
                        </Field>
                      </div>
                    )}
                    {!entry && entityId && !fromRequest && !linkedRequest ? (
                      <details className="schedule-more-fields">
                        <summary>Reuse customer name from an existing quote</summary>
                        <ScheduleLookup
                          key={entityId}
                          api={api}
                          entityId={entityId}
                          type="QUOTES"
                          label="Search quote number or customer"
                          onChoose={(value) => {
                            setCustomer(value.customerName ?? "");
                            changed();
                          }}
                          onAccessDenied={onAccessDenied}
                        />
                      </details>
                    ) : null}
                  </>
                )}
              </section>

              <section aria-labelledby="schedule-time-heading">
                <h3 id="schedule-time-heading">Schedule</h3>
                <SchedulePeriods
                  periods={shownPeriods}
                  savedIds={savedIds}
                  errors={errors}
                  canAdd={multiplePeriods && editable}
                  startRef={startField}
                  onChange={(next) => {
                    setPeriods((all) => all.map((p) => (p.id === next.id ? next : p)));
                    setTimeChosen(true);
                    changed();
                  }}
                  onRemove={(id) => {
                    setPeriods((all) => all.filter((p) => p.id !== id));
                    changed();
                  }}
                  onAdd={() => {
                    setPeriods((all) => [
                      ...all,
                      nextPeriod(all[all.length - 1]!, crypto.randomUUID()),
                    ]);
                    setTimeChosen(true);
                    changed();
                  }}
                />
                <ScheduleWorkers
                  employees={employees}
                  selected={assigned}
                  single={false}
                  disabled={locked || (!!entry && profile.role === "STANDARD_USER")}
                  overlaps={overlaps}
                  error={errors.employees}
                  onChange={setEmployees}
                />
                {operational && multiplePeriods ? (
                  <p className="supporting">
                    These employees are assigned to each work period created here. To use different
                    employees, create another work period separately.
                  </p>
                ) : null}
                {commitments.error ? (
                  <p className="supporting">
                    Overlaps could not be checked yet. They are still checked when you save.
                  </p>
                ) : null}
                {!operational && assigned.length > 1 ? (
                  <label className="schedule-responsible">
                    Responsible employee
                    <select value={responsibleId} onChange={(e) => setResponsible(e.target.value)}>
                      {employees
                        .filter((p) => assigned.includes(p.id))
                        .map((p) => (
                          <option key={p.id} value={p.id}>
                            {p.name}
                          </option>
                        ))}
                    </select>
                  </label>
                ) : null}
              </section>

              <section aria-labelledby="schedule-details-heading">
                <h3 id="schedule-details-heading">Details</h3>
                {requestDetails || (fromRequest && !jobId) ? (
                  requestDetails || entry ? (
                    <div className="schedule-job">
                      <dl>
                        <div>
                          <dt>Customer</dt>
                          <dd>{customer || "Not recorded"}</dd>
                        </div>
                        <div>
                          <dt>Contact</dt>
                          <dd>{contact || "Not recorded"}</dd>
                        </div>
                        <div className="wide">
                          <dt>Site</dt>
                          <dd>{site || "Not recorded"}</dd>
                        </div>
                        <div className="wide">
                          <dt>Issue</dt>
                          <dd>{description || "Not recorded"}</dd>
                        </div>
                      </dl>
                      <p className="supporting">Correct these on the service request.</p>
                      {errors.details ? (
                        <p className="schedule-field-error">{errors.details}</p>
                      ) : null}
                    </div>
                  ) : null
                ) : !operational ? (
                  <>
                    <Field label="Appointment description" error={errors.description}>
                      {(props) => (
                        <textarea
                          {...props}
                          maxLength={4000}
                          rows={2}
                          value={description}
                          onChange={(e) => setDescription(e.target.value)}
                        />
                      )}
                    </Field>
                    {visitFields}
                  </>
                ) : null}
                <details className="schedule-more-fields" open={!!entry?.notes}>
                  <summary>Add notes</summary>
                  <label>
                    {fromRequest
                      ? "Notes for vWork (optional, never on the invoice)"
                      : "Notes (optional)"}
                    <textarea
                      maxLength={4000}
                      rows={3}
                      value={notes}
                      onChange={(e) => setNotes(e.target.value)}
                    />
                  </label>
                </details>
              </section>
            </fieldset>

            {workflow && (entry.status === "SCHEDULED" || entry.status === "AWAITING_QUOTE") ? (
              <section className="schedule-workflow" aria-labelledby="schedule-visit-heading">
                <div className="schedule-workflow-head">
                  <h3 id="schedule-visit-heading">Visit status</h3>
                  <span className="badge information">{statusName(entry.status)}</span>
                </div>
                {entry.status === "SCHEDULED" ? (
                  <>
                    <p className="supporting">
                      Saving changes does not complete the visit. Completing it is a separate step
                      that updates its workflow status.
                    </p>
                    {entry.serviceRequestId ? (
                      <VisitOutcome
                        value={assessment}
                        submitted={assessmentChecked}
                        templates={jobTypes}
                        templatesFailed={jobTypesOwner === jobTypesFor && jobTypesFailed}
                        onRetryTemplates={() => {
                          setJobTypes(null);
                          setJobTypesFailed(false);
                          setJobTypesAttempt((attempt) => attempt + 1);
                        }}
                        disabled={frozen || edited}
                        quoteLinked={quoteLinked}
                        onChange={(value) => {
                          setAssessment(value);
                          setError("");
                          onDirty(true);
                        }}
                      />
                    ) : null}
                    {!entry.serviceRequestId && !canPrepareQuote ? (
                      <p className="supporting">
                        Completing this visit requires Quotes write access.
                      </p>
                    ) : null}
                    {edited ? (
                      <p className="supporting" id="schedule-complete-hint">
                        Save your changes before completing this visit.
                      </p>
                    ) : null}
                    <Button
                      type="button"
                      className="schedule-complete"
                      aria-describedby={edited ? "schedule-complete-hint" : undefined}
                      disabled={frozen || edited || (!entry.serviceRequestId && !canPrepareQuote)}
                      onClick={askToComplete}
                    >
                      Complete visit
                    </Button>
                  </>
                ) : (
                  <fieldset disabled={frozen || edited}>
                    <h4>Prepare quote</h4>
                    {edited ? (
                      <p>Save or discard schedule edits before progressing quote preparation.</p>
                    ) : null}
                    <p>Choose an existing quote from this entity to complete the My Work task.</p>
                    <ScheduleSearch
                      api={api}
                      entityId={entry.entityId}
                      type="QUOTES"
                      onChoose={(quote) => void action("quote", quote.id)}
                    />
                  </fieldset>
                )}
              </section>
            ) : null}

            {entry && (entry.externalJobId || (onAddPeriod && canAddPeriod(entry))) ? (
              <div className="action-row">
                {entry.externalJobId ? (
                  <Link
                    href={recordPath("vworkjobs", entry.entityId, entry.externalJobId)}
                    onNavigate={() => onOpenJob(entry.entityId, entry.externalJobId!)}
                  >
                    Open vWork job {jobLabel(entry)}
                  </Link>
                ) : null}
                {onAddPeriod && canAddPeriod(entry) ? (
                  <Button disabled={frozen || edited} onClick={() => onAddPeriod(entry)}>
                    Add another work period
                  </Button>
                ) : null}
              </div>
            ) : null}

            {conflict ? (
              <section
                aria-label="Scheduling conflicts"
                className="schedule-sync-warning"
                ref={conflictSummary}
                tabIndex={-1}
              >
                <h3>
                  Overlapping commitments
                  {shownPeriods.length > 1
                    ? ` · Work period ${shownPeriods.findIndex((p) => p.id === conflict.periodId) + 1}`
                    : ""}
                </h3>
                <ul>
                  {conflict.items.map((c) => (
                    <li key={`${c.entryId}:${c.employeeId}`}>
                      {c.employeeName}: {c.activity} ·{" "}
                      {dateLabel(localInput(c.startsAt).slice(0, 10))} {timeLabel(c.startsAt)}–
                      {timeLabel(c.endsAt)}
                    </li>
                  ))}
                </ul>
                <label className="schedule-check">
                  <input
                    type="checkbox"
                    checked={accepted}
                    onChange={(e) => setAccepted(e.target.checked)}
                  />
                  I acknowledge these conflicts and want to save this schedule.
                </label>
              </section>
            ) : null}
            {entry && editable ? (
              <section className="schedule-danger-zone" aria-label="Cancel">
                <Button
                  type="button"
                  variant="destructive"
                  className="schedule-cancel"
                  onClick={() => setConfirming("cancel")}
                  disabled={frozen || edited}
                >
                  {operational ? "Cancel work period" : "Cancel appointment"}
                </Button>
                {edited ? (
                  <p className="supporting">Save or discard your changes before cancelling.</p>
                ) : null}
              </section>
            ) : null}
          </div>

          <div className="schedule-footer">
            {summary && editable ? <p className="supporting">{summary}</p> : null}
            <div className="schedule-footer-actions">
              {editable ? (
                <Button
                  variant="primary"
                  type="submit"

                  aria-disabled={busy}
                  aria-busy={busy}
                  disabled={
                    contactBusy || (!!conflict && !accepted) || (!!entry && !edited && !busy)
                  }
                >
                  {busy ? "Saving…" : saveLabel}
                </Button>
              ) : null}
              <Button variant="tertiary" onClick={onClose} disabled={frozen}>
                Back to calendar
              </Button>
            </div>
          </div>
        </form>
      </section>
      {entry && confirming === "complete" ? (
        <CompleteVisitDialog
          entry={entry}
          assessment={assessment}
          quoteLinked={quoteLinked}
          problem={completionBlock(false)}
          busy={busy}
          onConfirm={() => void action("complete")}
          onBack={() => setConfirming(null)}
        />
      ) : null}
      {entry && confirming === "cancel" ? (
        <ScheduleActionDialog
          title={operational ? "Cancel this work period?" : "Cancel this appointment?"}
          confirmLabel={operational ? "Cancel work period" : "Cancel appointment"}
          backLabel="Keep it"
          busyLabel="Cancelling…"
          busy={busy}
          destructive
          onConfirm={() => void action("cancel")}
          onBack={() => setConfirming(null)}
        >
          <p>
            Cancel this commitment for {entry.entityName}? Its job and history will be retained.
          </p>
        </ScheduleActionDialog>
      ) : null}
    </Modal>
  );
}
