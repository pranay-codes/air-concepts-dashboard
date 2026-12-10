import { useCallback, useEffect, useRef, useState } from "react";
import { Modal } from "../ui/Modal";
import { apiMessage, isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import type { Entity, Profile } from "../api/contracts";
import type {
  ScheduleChoice,
  ScheduleConflict,
  ScheduleDraft,
  ScheduleEmployee,
  ScheduleEntry,
  ScheduleContactDetails,
} from "./contracts";
import {
  canEdit,
  dateLabel,
  localInput,
  timeLabel,
  wallInstant,
  wallTimeCandidates,
  offsetForInstant,
} from "./calendarModel";
import { ScheduleSearch } from "./ScheduleSearch";
import { ScheduleContactPicker } from "./ScheduleContactPicker";

export type ScheduleSelection = {
  id: string;
  entry?: ScheduleEntry;
  day: string;
  employeeId?: string;
  entityId?: string;
  job?: ScheduleChoice;
  startsAt?: string;
  endsAt?: string;
};
export function ScheduleForm({
  api,
  profile,
  entities,
  employees,
  selection,
  onClose,
  onSaved,
  onAccessDenied,
  onDirty,
  onOpenJob,
}: {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  employees: ScheduleEmployee[];
  selection: ScheduleSelection;
  onClose(): void;
  onSaved(): HTMLElement | null | void;
  onAccessDenied(): void;
  onDirty(value: boolean): void;
  onOpenJob(entity: string, external: string): void;
}) {
  const entry = selection.entry;
  const [entityId, setEntity] = useState(
    entry?.entityId ?? selection.job?.entityId ?? selection.entityId ?? entities[0]?.id ?? "",
  );
  const [kind, setKind] = useState(entry?.kind ?? (selection.job ? "OPERATIONAL" : "QUOTING"));
  const [job, setJob] = useState<ScheduleChoice | null>(selection.job ?? null);
  const [customer, setCustomer] = useState(entry?.customerName ?? "");
  const [contact, setContact] = useState(
    entry?.contactDetails === "Not recorded in local job" ? "" : (entry?.contactDetails ?? ""),
  );
  const [site, setSite] = useState(
    entry?.siteAddress === "Not recorded in local job" ? "" : (entry?.siteAddress ?? ""),
  );
  const [linkedContact, setLinkedContact] = useState<{ id: string; name: string } | null>(
    entry?.xeroContactId
      ? { id: entry.xeroContactId, name: entry.xeroContactName ?? "Linked contact" }
      : null,
  );
  const [postalAddress, setPostalAddress] = useState("");
  const [contactBusy, setContactBusy] = useState(false);
  const [description, setDescription] = useState(entry?.description ?? "");
  const [notes, setNotes] = useState(entry?.notes ?? "");
  const [start, setStart] = useState(
    selection.startsAt
      ? localInput(selection.startsAt)
      : entry
        ? localInput(entry.startsAt)
        : `${selection.day}T08:00`,
  );
  const [end, setEnd] = useState(
    selection.endsAt
      ? localInput(selection.endsAt)
      : entry
        ? localInput(entry.endsAt)
        : `${selection.day}T09:00`,
  );
  const originalStart = selection.startsAt ?? entry?.startsAt;
  const originalEnd = selection.endsAt ?? entry?.endsAt;
  const [startChanged, setStartChanged] = useState(false);
  const [endChanged, setEndChanged] = useState(false);
  const [startOffset, setStartOffset] = useState(() =>
    originalStart ? offsetForInstant(originalStart) : 0,
  );
  const [endOffset, setEndOffset] = useState(() =>
    originalEnd ? offsetForInstant(originalEnd) : 0,
  );
  const [employeeIds, setEmployees] = useState(
    entry?.employeeIds ??
      [
        selection.employeeId ??
          (employees.some((person) => person.id === profile.subject && person.active)
            ? profile.subject
            : employees.find((person) => person.active)?.id),
      ].filter((id): id is string => !!id),
  );
  const [responsible, setResponsible] = useState(entry?.responsibleId ?? employeeIds[0] ?? "");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [edited, setEdited] = useState(
    !!entry &&
      ((selection.startsAt !== undefined && selection.startsAt !== entry.startsAt) ||
        (selection.endsAt !== undefined && selection.endsAt !== entry.endsAt)),
  );
  const [ack, setAck] = useState<string | null>(null);
  const [accepted, setAccepted] = useState(false);
  const [conflicts, setConflicts] = useState<ScheduleConflict[]>([]);
  const errorSummary = useRef<HTMLParagraphElement>(null);
  const editor = useRef<HTMLElement>(null);
  const startField = useRef<HTMLInputElement>(null);
  const savedFocus = useRef<HTMLElement | null>(null);
  const getSavedFocus = useCallback(() => savedFocus.current, []);
  const conflictSummary = useRef<HTMLElement>(null);
  useEffect(() => {
    if (error) (conflicts.length ? conflictSummary.current : errorSummary.current)?.focus();
  }, [error, conflicts.length]);
  useEffect(() => {
    if (busy) editor.current?.focus();
  }, [busy]);
  useEffect(() => () => onDirty(false), [onDirty]);
  const editable = !entry || canEdit(profile, entry);
  const workflow =
    entry?.kind === "QUOTING" &&
    (profile.role !== "STANDARD_USER" || entry.responsibleId === profile.subject);
  function changed() {
    setEdited(true);
    onDirty(true);
    setAck(null);
    setAccepted(false);
    setConflicts([]);
  }
  function chooseContact(profile: ScheduleContactDetails) {
    if (profile.entityId !== entityId) return;
    setLinkedContact({ id: profile.id, name: profile.name });
    setContact(profile.contactDetails);
    setSite(profile.streetAddress);
    setPostalAddress(profile.postalAddress);
    if (kind === "QUOTING") setCustomer(profile.name);
    changed();
  }
  async function action(name: "complete" | "quote" | "cancel", quote?: string) {
    if (!entry || busy || contactBusy) return;
    if (edited) {
      setError("Save or discard your schedule edits before changing its workflow status.");
      return;
    }
    if (
      name === "cancel" &&
      !window.confirm(
        `Cancel this commitment for ${entry.entityName}? Its job and history will be retained.`,
      )
    )
      return;
    setBusy(true);
    setError("");
    try {
      await api.scheduleAction(entry.id, name, entry.version, quote);
      onDirty(false);
      savedFocus.current = onSaved() ?? null;
    } catch (e) {
      if (isAccessFailure(e)) onAccessDenied();
      setError(apiMessage(e));
    } finally {
      setBusy(false);
    }
  }
  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (busy || contactBusy) return;
    setError("");
    try {
      if (
        (wallTimeCandidates(start).length > 1 && startOffset === -1) ||
        (wallTimeCandidates(end).length > 1 && endOffset === -1)
      )
        throw new Error("Choose which daylight-saving offset applies.");
      const startsAt =
          !startChanged && originalStart ? originalStart : wallInstant(start, startOffset),
        endsAt = !endChanged && originalEnd ? originalEnd : wallInstant(end, endOffset);
      if (Date.parse(endsAt) <= Date.parse(startsAt)) throw new Error("End must be after start.");
      if (profile.role === "STANDARD_USER" && Date.parse(startsAt) < Date.now())
        throw new Error("Past or already-started schedules require a Director or Financial Admin.");
      if (!employeeIds.length) throw new Error("Choose at least one employee.");
      if (kind === "OPERATIONAL" && !entry?.jobId && !job)
        throw new Error("Choose an existing operational job.");
      if (kind === "OPERATIONAL" && employeeIds.length !== 1)
        throw new Error("Choose exactly one worker. All periods for the job use that worker.");
      const body: ScheduleDraft = {
        entityId,
        kind,
        jobId: kind === "OPERATIONAL" ? (entry?.jobId ?? job?.id ?? null) : null,
        customerName: customer,
        contactDetails: contact,
        siteAddress: site,
        description,
        notes,
        startsAt,
        endsAt,
        employeeIds,
        responsibleId: kind === "QUOTING" ? responsible : null,
        version: entry?.version ?? -1,
        acknowledgement: accepted ? ack : null,
        xeroContactId: linkedContact?.id ?? null,
      };
      setBusy(true);
      const result = await api.saveSchedule(selection.id, body);
      if (!result.saved) {
        setConflicts(result.conflicts);
        setAck(result.acknowledgement);
        setAccepted(false);
        setError("Review the current conflicts and explicitly acknowledge them before saving.");
        return;
      }
      onDirty(false);
      savedFocus.current = onSaved() ?? null;
    } catch (e) {
      if (isAccessFailure(e)) onAccessDenied();
      setError(e instanceof Error && !("code" in e) ? e.message : apiMessage(e));
    } finally {
      setBusy(false);
    }
  }
  function chooseJob(value: ScheduleChoice) {
    changed();
    setJob(value);
    setTimeout(() => startField.current?.focus(), 0);
  }
  const content = (
    <section
      className="schedule-editor"
      ref={editor}
      tabIndex={-1}
      data-autofocus
      aria-label="Schedule fields"
    >
      <button
        type="button"
        className="schedule-close"
        aria-label="Close schedule"
        onClick={onClose}
        disabled={busy || contactBusy}
      >
        ×
      </button>
      <p>
        Times are Pacific/Auckland.{" "}
        {entry ? `Status: ${entry.status.replaceAll("_", " ")}` : "Choose an entity before saving."}
      </p>
      {entry?.syncStatus ? (
        <p role="status" className="schedule-sync-warning">
          vWork: {entry.syncStatus}.{" "}
          {entry.syncError === "VWORK_SCHEDULING_UNSUPPORTED"
            ? "Saved locally. vWork cannot yet represent independent work periods through a verified API. Ask an administrator to review dispatch; this entry has not been sent."
            : entry.syncError}
        </p>
      ) : null}
      {entry?.externalJobId ? (
        <button type="button" onClick={() => onOpenJob(entry.entityId, entry.externalJobId!)}>
          Open vWork job {entry.externalJobId}
        </button>
      ) : null}
      {entry?.xeroQuoteId ? (
        <p>
          <a
            href={`https://go.xero.com/app/quotes/view/${encodeURIComponent(entry.xeroQuoteId)}`}
            target="_blank"
            rel="noreferrer"
          >
            Open linked Xero quote {entry.quoteNumber}
          </a>
        </p>
      ) : null}
      {error ? (
        <p role="alert" className="schedule-error" ref={errorSummary} tabIndex={-1}>
          {error}
        </p>
      ) : null}
      {!editable ? (
        <p>Schedule times and assignments are read-only for your role or this terminal record.</p>
      ) : null}
      <form onSubmit={(e) => void save(e)}>
        <fieldset
          disabled={!editable || busy || contactBusy}
          onChange={(event) => {
            if (!(event.target instanceof HTMLInputElement && event.target.type === "search"))
              changed();
          }}
        >
          <legend>Activity and entity</legend>
          <div className="schedule-fields">
            <label>
              Entity
              <select
                value={entityId}
                disabled={!!entry}
                onChange={(e) => {
                  setEntity(e.target.value);
                  setJob(null);
                  if (linkedContact) {
                    setLinkedContact(null);
                    setContact("");
                    setSite("");
                    setPostalAddress("");
                    if (kind === "QUOTING") setCustomer("");
                  }
                }}
                required
              >
                {entities.map((entity) => (
                  <option key={entity.id} value={entity.id}>
                    {entity.displayName}
                  </option>
                ))}
              </select>
            </label>
            <label>
              Activity type
              <select
                value={kind}
                disabled={!!entry}
                onChange={(e) => {
                  setKind(e.target.value);
                  if (e.target.value === "OPERATIONAL") setEmployees(employeeIds.slice(0, 1));
                }}
              >
                <option value="QUOTING">Quoting appointment</option>
                <option value="OPERATIONAL">Operational job</option>
              </select>
            </label>
          </div>
          {entityId ? (
            <ScheduleContactPicker
              key={entityId}
              api={api}
              entityId={entityId}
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
          ) : null}
          {postalAddress ? (
            <p className="supporting">
              Xero postal address: {postalAddress}. This has not been used as the site address.
            </p>
          ) : null}
          {kind === "OPERATIONAL" ? (
            <>
              <p>
                {entry?.externalJobId
                  ? `Job ${entry.externalJobId}`
                  : job
                    ? `Job ${job.label} · ${job.customerName}`
                    : "Select an active existing vWork job."}{" "}
                One worker is used for every work period.
              </p>
              {!entry && entityId ? (
                <details open={!job}>
                  <summary>{job ? "Change selected job" : "Choose a job"}</summary>
                  <ScheduleSearch
                    key={entityId}
                    api={api}
                    entityId={entityId}
                    type="JOBS"
                    onChoose={chooseJob}
                  />
                </details>
              ) : null}
              {entry || job ? (
                <dl className="schedule-fields">
                  <div>
                    <dt>Customer</dt>
                    <dd>{entry?.customerName ?? job?.customerName ?? "Not recorded"}</dd>
                  </div>
                  <div>
                    <dt>Description</dt>
                    <dd>{entry?.description ?? job?.description ?? "Not recorded"}</dd>
                  </div>
                  {entry ? (
                    <div>
                      <dt>
                        Operational job status:{" "}
                        {entry.jobStatus
                          ? entry.jobStatus[0] +
                            entry.jobStatus.slice(1).toLowerCase().replaceAll("_", " ")
                          : "Not recorded"}
                      </dt>
                      <dd>Commitment status: {entry.status.replaceAll("_", " ")}</dd>
                    </div>
                  ) : null}
                </dl>
              ) : null}
              <p className="supporting">
                Available details come from the stored job. No job or invoice is created by
                scheduling.
              </p>
            </>
          ) : (
            <>
              {!entry && entityId ? (
                <details>
                  <summary>Reuse customer name from an existing quote</summary>
                  <ScheduleSearch
                    key={entityId}
                    api={api}
                    entityId={entityId}
                    type="QUOTES"
                    onChoose={(value) => {
                      setCustomer(value.customerName ?? "");
                      changed();
                    }}
                  />
                </details>
              ) : null}
              <div className="schedule-fields">
                <label>
                  Customer name
                  <input
                    required
                    maxLength={500}
                    value={customer}
                    onChange={(e) => setCustomer(e.target.value)}
                  />
                </label>
                <label>
                  Appointment description
                  <textarea
                    required
                    maxLength={4000}
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                  />
                </label>
              </div>
            </>
          )}
          <div className="schedule-fields">
            <label>
              Contact details{kind === "OPERATIONAL" ? " (optional)" : ""}
              <textarea
                required={kind === "QUOTING"}
                maxLength={2000}
                rows={3}
                value={contact}
                onChange={(e) => setContact(e.target.value)}
              />
            </label>
            <label>
              Site address{kind === "OPERATIONAL" ? " (optional)" : ""}
              <input
                required={kind === "QUOTING"}
                maxLength={2000}
                value={site}
                onChange={(e) => setSite(e.target.value)}
              />
            </label>
          </div>
          <p className="supporting">
            Use the physical visit address. You can edit the copied contact details without changing
            Xero.
          </p>
          <div className="schedule-fields">
            <label>
              Start (Auckland)
              <input
                required
                ref={startField}
                type="datetime-local"
                value={start}
                onChange={(e) => {
                  setStart(e.target.value);
                  setStartChanged(true);
                  setStartOffset(-1);
                }}
              />
            </label>
            <label>
              End (Auckland)
              <input
                required
                type="datetime-local"
                value={end}
                onChange={(e) => {
                  setEnd(e.target.value);
                  setEndChanged(true);
                  setEndOffset(-1);
                }}
              />
            </label>
            {[
              [start, startOffset, setStartOffset, "Start"],
              [end, endOffset, setEndOffset, "End"],
            ].map(([value, offset, setOffset, label]) => {
              // Two instants can share a wall time at the autumn transition.
              if (
                typeof value !== "string" ||
                typeof offset !== "number" ||
                typeof setOffset !== "function"
              )
                return null;
              const options = wallTimeCandidates(value);
              return options.length > 1 ? (
                <label key={String(label)}>
                  {String(label)} daylight-saving offset
                  <select
                    required
                    value={offset}
                    onChange={(e) => {
                      setOffset(Number(e.target.value));
                      if (label === "Start") setStartChanged(true);
                      else setEndChanged(true);
                    }}
                  >
                    <option value={-1}>Choose an offset</option>
                    {options.map((instant, i) => (
                      <option key={instant} value={i}>
                        {i === 0 ? "NZDT (UTC+13)" : "NZST (UTC+12)"}
                      </option>
                    ))}
                  </select>
                </label>
              ) : null;
            })}
          </div>
          <fieldset>
            <legend>{kind === "OPERATIONAL" ? "Worker" : "Assigned employees"}</legend>
            <div className="schedule-people">
              {employees
                .filter((p) => p.active || employeeIds.includes(p.id))
                .map((p) => (
                  <label key={p.id}>
                    <input
                      type={kind === "OPERATIONAL" ? "radio" : "checkbox"}
                      name="schedule-employees"
                      checked={employeeIds.includes(p.id)}
                      disabled={
                        (!p.active && !employeeIds.includes(p.id)) ||
                        (!!entry && profile.role === "STANDARD_USER")
                      }
                      onChange={(e) => {
                        const next =
                          kind === "OPERATIONAL"
                            ? [p.id]
                            : e.target.checked
                              ? [...employeeIds, p.id]
                              : employeeIds.filter((id) => id !== p.id);
                        setEmployees(next);
                        if (!next.includes(responsible)) setResponsible(next[0] ?? "");
                      }}
                    />
                    {p.name}
                    {p.active ? "" : " (Inactive)"}
                  </label>
                ))}
            </div>
          </fieldset>
          {kind === "QUOTING" ? (
            <label>
              Responsible employee
              <select required value={responsible} onChange={(e) => setResponsible(e.target.value)}>
                {employees
                  .filter((p) => employeeIds.includes(p.id))
                  .map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.name}
                    </option>
                  ))}
              </select>
            </label>
          ) : null}
          <label>
            Notes (optional)
            <textarea maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} />
          </label>
        </fieldset>
        {conflicts.length ? (
          <section
            aria-label="Scheduling conflicts"
            className="schedule-sync-warning"
            ref={conflictSummary}
            tabIndex={-1}
          >
            <h3>Overlapping commitments</h3>
            <ul>
              {conflicts.map((c) => (
                <li key={`${c.entryId}:${c.employeeId}`}>
                  {c.employeeName}: {c.activity} · {dateLabel(localInput(c.startsAt).slice(0, 10))}{" "}
                  {timeLabel(c.startsAt)}–{timeLabel(c.endsAt)}
                </li>
              ))}
            </ul>
            <label>
              <input
                type="checkbox"
                checked={accepted}
                onChange={(e) => setAccepted(e.target.checked)}
              />
              I acknowledge these conflicts and want to save this schedule.
            </label>
          </section>
        ) : null}
        <div className="schedule-actions">
          {editable ? (
            <button
              type="submit"
              className="primary"
              aria-disabled={busy}
              disabled={contactBusy || (!!conflicts.length && !accepted)}
            >
              {busy ? "Saving…" : "Save schedule"}
            </button>
          ) : null}
          <button type="button" onClick={onClose} disabled={busy || contactBusy}>
            Back to calendar
          </button>
          {entry && editable ? (
            <button
              type="button"
              onClick={() => void action("cancel")}
              disabled={busy || contactBusy || edited}
            >
              Cancel commitment
            </button>
          ) : null}
        </div>
      </form>
      {workflow && edited ? (
        <p>Save or discard schedule edits before progressing quote preparation.</p>
      ) : null}
      {workflow && entry?.status === "SCHEDULED" ? (
        <button
          type="button"
          disabled={busy || contactBusy || edited}
          onClick={() => void action("complete")}
        >
          Mark visit complete
        </button>
      ) : null}
      {workflow && entry?.status === "AWAITING_QUOTE" ? (
        <fieldset disabled={busy || contactBusy || edited}>
          <h3>Prepare quote</h3>
          <p>Choose an existing quote from this entity to complete the My Work task.</p>
          <ScheduleSearch
            api={api}
            entityId={entry.entityId}
            type="QUOTES"
            onChoose={(quote) => void action("quote", quote.id)}
          />
        </fieldset>
      ) : null}
    </section>
  );
  return (
    <Modal
      title={entry ? "Schedule details" : "New schedule"}
      className="schedule-modal"
      returnFocusTo={getSavedFocus}
      onClose={() => {
        if (!busy && !contactBusy) onClose();
      }}
    >
      {content}
    </Modal>
  );
}
