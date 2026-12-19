import { Button } from "../ui/Action";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { Entity, Profile, StaffOption } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { useAction } from "../api/useAction";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { formatDate, formatMoney } from "../ui/format";
import { useMediaQuery } from "../ui/useMediaQuery";
import type { WorkItem, WorkItemQuery } from "./contracts";
import { JobDetail } from "./JobDetail";
import { SyncFreshness } from "./SyncFreshness";
import { PageHeader } from "../ui/PageHeader";
import { flagLabel, quoteStatusLabels, stageLabels } from "./stageText";
import { useRefreshOnSync } from "../sync/syncRevision";

const initial = (accepted = true): WorkItemQuery => ({
  xeroStatus: accepted ? "ACCEPTED" : undefined,
  page: 1,
  pageSize: 25,
  sort: "stageEnteredAt",
  direction: "ASC",
});
const ignoreDirty = () => {};
/** Below this width the list becomes cards; the table is used from tablet width upward. */
const compactQuery = "(width < 48rem)";
const savedNoticeMs = 4000;

interface RowControlProps {
  item: WorkItem;
  api: DashboardApi;
  profile: Profile;
  /** True shortly after this control saved, so the confirmation survives the list reload. */
  saved: boolean;
  onSaved(): void;
  onChanged(): void;
  onAccessDenied(): void;
  readOnly?: boolean;
}

/**
 * Disabling a control while it saves drops keyboard focus; put it back unless the user has moved on.
 */
function restoreFocus(control: HTMLElement | null) {
  requestAnimationFrame(() => {
    if (!document.activeElement || document.activeElement === document.body) control?.focus();
  });
}

function RowStatus({ busy, saved }: { busy: boolean; saved: boolean }) {
  return busy || saved ? (
    <span role="status" className="row-status">
      {busy ? "Saving…" : "Saved"}
    </span>
  ) : null;
}

function FollowUp({
  item,
  api,
  profile,
  saved,
  onSaved,
  onChanged,
  onAccessDenied,
  readOnly,
}: RowControlProps) {
  const [draft, setDraft] = useState({ version: item.version, value: item.followUpDate ?? "" });
  // A newer server version replaces the draft without remounting the control, which would lose focus.
  if (draft.version !== item.version)
    setDraft({ version: item.version, value: item.followUpDate ?? "" });
  const value = draft.value;
  const setValue = (next: string) => setDraft({ version: item.version, value: next });
  const input = useRef<HTMLInputElement>(null);
  const errorId = useId();
  // Keyed by version so an earlier failure clears when a newer copy of the row loads.
  const action = useAction(`${profile.subject}:${item.entityId}:${item.id}:${item.version}`);
  const canEdit =
    !readOnly &&
    item.stage !== "CLOSED" &&
    (profile.role === "DIRECTOR" ||
      profile.role === "FINANCIAL_ADMIN" ||
      item.owner?.id === profile.subject);
  const todayParts = new Intl.DateTimeFormat("en-NZ", {
    timeZone: "Pacific/Auckland",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(new Date());
  const today = ["year", "month", "day"]
    .map((part) => todayParts.find((entry) => entry.type === part)?.value)
    .join("-");
  const urgency =
    item.followUpDate && item.followUpDate <= today
      ? item.followUpDate === today
        ? "Due today"
        : "Overdue"
      : null;
  async function save(next: string) {
    if (next === (item.followUpDate ?? "")) return;
    setValue(next);
    const result = await action.run(
      (signal) =>
        api.updateWorkItem(
          item.entityId,
          item.id,
          next
            ? { version: item.version, followUpDate: next }
            : { version: item.version, clearFollowUp: true },
          signal,
        ),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
        restoreFocus(input.current);
      },
    );
    if (result) {
      onSaved();
      onChanged();
      restoreFocus(input.current);
    }
  }
  return (
    <div className="row-control">
      {canEdit ? (
        <input
          ref={input}
          aria-label={`Follow-up date for ${item.quoteNumber}`}
          aria-invalid={action.error ? true : undefined}
          aria-describedby={action.error ? errorId : undefined}
          type="date"
          value={value}
          disabled={action.busy}
          onChange={(event) => {
            // A partly typed date reports an empty value with badInput; wait for a complete date.
            if (event.target.validity.badInput) {
              setValue(event.target.value);
              return;
            }
            void save(event.target.value);
          }}
        />
      ) : (
        formatDate(item.followUpDate)
      )}
      {urgency ? (
        <span className={`badge ${urgency === "Overdue" ? "error" : "warning"}`}>{urgency}</span>
      ) : null}
      <RowStatus busy={action.busy} saved={saved} />
      {action.error ? (
        <p id={errorId} role="alert" className="row-error">
          {apiMessage(action.error)}
        </p>
      ) : null}
    </div>
  );
}
function OwnerSelect({
  item,
  choices,
  api,
  profile,
  saved,
  onSaved,
  onChanged,
  onAccessDenied,
}: RowControlProps & { choices: StaffOption[] }) {
  const select = useRef<HTMLSelectElement>(null);
  const errorId = useId();
  const action = useAction(`owner:${profile.subject}:${item.entityId}:${item.id}:${item.version}`);
  const current = item.owner?.id ?? "";
  // Keep the current owner selectable even if they are no longer an assignment choice.
  const options =
    item.owner && !choices.some((choice) => choice.id === item.owner?.id)
      ? [...choices, { id: item.owner.id, displayName: item.owner.displayName }]
      : choices;
  async function change(next: string) {
    if (next === current) return;
    const result = await action.run(
      (signal) =>
        api.updateWorkItem(
          item.entityId,
          item.id,
          next
            ? { version: item.version, ownerId: next }
            : { version: item.version, clearOwner: true },
          signal,
        ),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
        restoreFocus(select.current);
      },
    );
    if (result) {
      onSaved();
      onChanged();
      restoreFocus(select.current);
    }
  }
  return (
    <div className="row-control">
      <select
        ref={select}
        aria-label={`Owner for ${item.quoteNumber}`}
        aria-invalid={action.error ? true : undefined}
        aria-describedby={action.error ? errorId : undefined}
        value={current}
        disabled={action.busy}
        onChange={(event) => void change(event.target.value)}
      >
        <option value="">Unassigned</option>
        {options.map((choice) => (
          <option key={choice.id} value={choice.id}>
            {choice.displayName}
          </option>
        ))}
      </select>
      <RowStatus busy={action.busy} saved={saved} />
      {action.error ? (
        <p id={errorId} role="alert" className="row-error">
          {apiMessage(action.error)}
        </p>
      ) : null}
    </div>
  );
}
export function JobsList({
  api,
  entity,
  profile,
  onAccessDenied,
  onDirty = ignoreDirty,
  target,
  onTargetShown,
  onRecordChange,
  onOpenVworkJob,
  showSync = true,
  readOnly = false,
  editTarget,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  onAccessDenied(): void;
  onDirty?(value: boolean): void;
  /** A quote record to open straight away, from a link on another page. */
  target?: string | null;
  onTargetShown?(): void;
  onRecordChange?(id: string | null): void;
  onOpenVworkJob?(vworkJobId: string): void;
  showSync?: boolean;
  readOnly?: boolean;
  /** A quote record to open in its editor. */
  editTarget?: string | null;
}) {
  const scope = `${profile.subject}:${profile.role}:${entity.id}`;
  const ids = useId();
  const [state, setState] = useState(() => ({ scope, query: initial(), search: "" }));
  const [selection, setSelection] = useState<{ scope: string; id: string } | null>(
    target ? { scope: `${profile.subject}:${profile.role}:${entity.id}`, id: target } : null,
  );
  const trigger = useRef<HTMLButtonElement | null>(null);
  if (state.scope !== scope) setState({ scope, query: initial(), search: "" });
  useEffect(() => {
    if (!target) return;
    setSelection({ scope, id: target });
    onTargetShown?.();
    // Only a new link target opens a record; later renders must not reopen a closed one.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [target]);
  useEffect(() => {
    const timer = setTimeout(
      () =>
        setState((current) =>
          current.scope !== scope || (current.query.search ?? "") === current.search.trim()
            ? current
            : { ...current, query: { ...current.query, search: current.search.trim(), page: 1 } },
        ),
      300,
    );
    return () => clearTimeout(timer);
  }, [scope, state.search]);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.workItems(entity.id, state.query, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, state.query, onAccessDenied],
  );
  const resource = useResource(JSON.stringify([scope, state.query]), load, state.scope === scope);
  useRefreshOnSync(resource.revalidate, entity.id);
  const canAssignOwner =
    !readOnly && (profile.role === "DIRECTOR" || profile.role === "FINANCIAL_ADMIN");
  const loadChoices = useCallback((signal: AbortSignal) => api.staff(signal), [api]);
  const choices = useResource(`owner-choices:${profile.subject}`, loadChoices, canAssignOwner);
  const compact = useMediaQuery(compactQuery);
  // Which row control last saved, so its confirmation stays visible while the list reloads.
  const [savedControl, setSavedControl] = useState<string | null>(null);
  useEffect(() => {
    if (!savedControl) return;
    const timer = setTimeout(() => setSavedControl(null), savedNoticeMs);
    return () => clearTimeout(timer);
  }, [savedControl]);
  const rowControl = (item: WorkItem, field: "owner" | "followUp") => {
    const control = `${scope}:${item.id}:${field}`;
    return {
      item,
      api,
      profile,
      saved: savedControl === control,
      onSaved: () => setSavedControl(control),
      onChanged: resource.refresh,
      onAccessDenied,
      readOnly,
    };
  };
  const ownerCell = (item: WorkItem) =>
    canAssignOwner && item.stage !== "CLOSED" && !item.archived ? (
      <OwnerSelect {...rowControl(item, "owner")} choices={choices.data ?? []} />
    ) : (
      (item.owner?.displayName ?? "Unassigned")
    );
  const followUpCell = (item: WorkItem) =>
    item.archived ? (
      item.followUpDate ? (
        formatDate(item.followUpDate)
      ) : (
        "Not set"
      )
    ) : (
      <FollowUp key={item.id} {...rowControl(item, "followUp")} />
    );
  const page = state.query.page ?? 1;
  const filtered = Boolean(
    state.query.search ||
    state.query.stage ||
    state.query.late ||
    state.query.xeroStatus ||
    state.query.archived ||
    state.query.followUpDueBy,
  );
  const change = (patch: Partial<WorkItemQuery>) =>
    setState((current) => ({ ...current, query: { ...current.query, ...patch, page: 1 } }));
  const sort = (field: NonNullable<WorkItemQuery["sort"]>) =>
    change({
      sort: field,
      direction: state.query.sort === field && state.query.direction === "ASC" ? "DESC" : "ASC",
    });
  const heading = (text: string, field: NonNullable<WorkItemQuery["sort"]>) => (
    <th
      scope="col"
      className={field === "total" ? "money" : undefined}
      aria-sort={
        state.query.sort === field
          ? state.query.direction === "DESC"
            ? "descending"
            : "ascending"
          : undefined
      }
    >
      <Button className="sort-button" onClick={() => sort(field)}>
        {text}
        {state.query.sort === field ? (state.query.direction === "DESC" ? " ↓" : " ↑") : ""}
      </Button>
    </th>
  );
  const flags = (item: WorkItem) =>
    item.flags
      .filter((flag) => flag !== "JOB_ID_MISSING")
      .map((flag) => (
        <span className="badge warning" key={flag}>
          {flagLabel(flag)}
        </span>
      ));
  const selected = onRecordChange
    ? (target ?? null)
    : selection?.scope === scope
      ? selection.id
      : null;
  if (selected)
    return (
      <JobDetail
        readOnly={readOnly}
        startEditing={editTarget === selected}
        key={`${scope}:${selected}`}
        api={api}
        entity={entity}
        profile={profile}
        itemId={selected}
        onDirty={onDirty}
        onAccessDenied={onAccessDenied}
        onChanged={resource.refresh}
        onOpenVworkJob={onOpenVworkJob}
        onBack={() => {
          if (onRecordChange) onRecordChange(null);
          else setSelection(null);
          requestAnimationFrame(() => trigger.current?.focus());
        }}
      />
    );
  const open = (item: WorkItem) => (
    <Button
      className="row-title"
      onClick={(event) => {
        trigger.current = event.currentTarget;
        if (onRecordChange) onRecordChange(item.id);
        else setSelection({ scope, id: item.id });
      }}
    >
      {item.quoteNumber}
    </Button>
  );
  const stage = (item: WorkItem) => (
    <>
      <span className="badge information">{stageLabels[item.stage]}</span>{" "}
      {item.attention.length ? <span className="badge warning">Needs attention</span> : null}
    </>
  );

  function table(items: WorkItem[]) {
    return (
      <div className="data-grid-scroll" role="region" aria-label="Quotes table" tabIndex={0}>
        <table className="data-grid">
          <caption>Quotes · {entity.displayName}</caption>
          <thead>
            <tr>
              {heading("Quote", "quoteNumber")}
              <th scope="col">Job ID</th>
              {heading("Customer", "customer")}
              <th scope="col">Entity</th>
              {heading("Total", "total")}
              <th scope="col">Xero status</th>
              <th scope="col">Stage</th>
              <th scope="col">Owner</th>
              {heading("Follow-up", "followUpDate")}
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={item.id}>
                <th scope="row">{open(item)}</th>
                <td>
                  {item.jobId || "Not recorded"} {flags(item)}
                </td>
                <td className="wrap">{item.customerName || "Not recorded"}</td>
                <td>{item.entityName}</td>
                <td className="money">{formatMoney(item.quoteTotal, item.currency)}</td>
                <td>{quoteStatusLabels[item.xeroQuoteStatus]}</td>
                <td className="badges">{stage(item)}</td>
                <td>{ownerCell(item)}</td>
                <td>{followUpCell(item)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    );
  }

  function cards(items: WorkItem[]) {
    return (
      <ul className="work-cards" aria-label="Quotes">
        {items.map((item) => (
          <li key={item.id}>
            <article className="card work-card">
              <h3>{open(item)}</h3>
              <p>{item.customerName || "Customer not recorded"}</p>
              <p className="supporting">
                {item.entityName} · Job ID: {item.jobId || "Not recorded"} {flags(item)}
              </p>
              <p>{stage(item)}</p>
              <dl className="mywork-facts">
                <div>
                  <dt>Total</dt>
                  <dd className="money">{formatMoney(item.quoteTotal, item.currency)}</dd>
                </div>
                <div>
                  <dt>Xero status</dt>
                  <dd>{quoteStatusLabels[item.xeroQuoteStatus]}</dd>
                </div>
                <div>
                  <dt>Owner</dt>
                  <dd>{ownerCell(item)}</dd>
                </div>
                <div>
                  <dt>Follow-up</dt>
                  <dd>{followUpCell(item)}</dd>
                </div>
              </dl>
            </article>
          </li>
        ))}
      </ul>
    );
  }

  return (
    <section aria-labelledby="jobs-heading">
      {showSync ? (
        <SyncFreshness
          api={api}
          entity={entity}
          profile={profile}
          onAccessDenied={onAccessDenied}
          header={{
            title: "Quotes",
            headingId: "jobs-heading",
            context: (
              <>
                <strong>{entity.displayName}</strong> · Quotes and jobs
              </>
            ),
          }}
          dashboardUpdatedAt={resource.loadedAt}
        />
      ) : (
        <PageHeader
          title="Quotes"
          headingId="jobs-heading"
          context={
            <>
              <strong>{entity.displayName}</strong> · Quotes and jobs
            </>
          }
        />
      )}
      <div className="work-toolbar">
        <label className="checkbox-label">
          <input
            type="checkbox"
            checked={Boolean(state.query.archived)}
            onChange={(event) =>
              change({
                archived: event.target.checked,
                xeroStatus: event.target.checked ? undefined : "ACCEPTED",
              })
            }
          />
          Show archived quotes
        </label>
        <div className="work-field">
          <label htmlFor={`${ids}-search`}>Search jobs</label>
          <input
            id={`${ids}-search`}
            type="search"
            value={state.search}
            maxLength={200}
            onChange={(event) => setState((s) => ({ ...s, search: event.target.value }))}
          />
        </div>
        <div className="work-field">
          <label htmlFor={`${ids}-status`}>Xero status</label>
          <select
            id={`${ids}-status`}
            value={state.query.xeroStatus ?? ""}
            onChange={(event) =>
              change({
                xeroStatus: (event.target.value || undefined) as WorkItemQuery["xeroStatus"],
              })
            }
          >
            <option value="">All statuses</option>
            {Object.entries(quoteStatusLabels).map(([key, value]) => (
              <option key={key} value={key}>
                {value}
              </option>
            ))}
          </select>
        </div>
        <div className="work-field">
          <label htmlFor={`${ids}-due`}>Follow-up due by</label>
          <input
            id={`${ids}-due`}
            type="date"
            value={state.query.followUpDueBy ?? ""}
            onChange={(event) => change({ followUpDueBy: event.target.value || undefined })}
          />
        </div>
        <div className="work-field">
          <label htmlFor={`${ids}-stage`}>Stage</label>
          <select
            id={`${ids}-stage`}
            value={state.query.stage ?? ""}
            onChange={(event) =>
              change({ stage: (event.target.value || undefined) as WorkItemQuery["stage"] })
            }
          >
            <option value="">All stages</option>
            {Object.entries(stageLabels).map(([key, value]) => (
              <option key={key} value={key}>
                {value}
              </option>
            ))}
          </select>
        </div>
        <label className="checkbox-label">
          <input
            type="checkbox"
            checked={Boolean(state.query.late)}
            onChange={(event) => change({ late: event.target.checked || undefined })}
          />{" "}
          Late only
        </label>
        {filtered || state.search ? (
          <Button
            variant="tertiary"
            onClick={() => setState({ scope, query: initial(false), search: "" })}
          >
            Clear filters
          </Button>
        ) : null}
      </div>
      {resource.status === "loading" ? <Loading label="Loading jobs…" /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry jobs" />
      ) : null}
      {resource.status === "refreshing" ? <p role="status">Refreshing jobs…</p> : null}
      {resource.data ? (
        <div aria-busy={resource.status === "refreshing"}>
          <p className="work-count" aria-live="polite">
            {resource.data.total} {resource.data.total === 1 ? "job" : "jobs"} found
          </p>
          {resource.data.total === 0 ? (
            <Notice>
              {filtered
                ? "No jobs match these filters. Clear filters to see more."
                : "No jobs are available for this entity."}
            </Notice>
          ) : null}
          {resource.data.items.length
            ? compact
              ? cards(resource.data.items)
              : table(resource.data.items)
            : null}
          <nav className="work-pagination" aria-label="Jobs pagination">
            <Button
              variant="icon"
              aria-label="Previous page"
              title="Previous page"
              disabled={page <= 1}
              onClick={() => setState((s) => ({ ...s, query: { ...s.query, page: page - 1 } }))}
            >
              ‹
            </Button>
            <span>
              Page {page} of {Math.max(1, resource.data.totalPages)}
            </span>
            <Button
              variant="icon"
              aria-label="Next page"
              title="Next page"
              disabled={page >= resource.data.totalPages}
              onClick={() => setState((s) => ({ ...s, query: { ...s.query, page: page + 1 } }))}
            >
              ›
            </Button>
          </nav>
        </div>
      ) : null}
    </section>
  );
}
