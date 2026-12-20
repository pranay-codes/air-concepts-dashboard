import { useCallback, useContext, useEffect, useId, useMemo, useRef, useState } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { useAssignedSchedule } from "../scheduling/useAssignedSchedule";
import { usePreparationWork } from "../scheduling/usePreparationWork";
import { RequestNavigationContext } from "../servicerequests/navigation";
import { useRequestWork } from "../servicerequests/ServiceRequestWork";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Button } from "../ui/Action";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { formatFetchTime } from "../ui/format";
import { PageHeader, type PageHeaderProps } from "../ui/PageHeader";
import { useMediaQuery } from "../ui/useMediaQuery";
import { JobDetail } from "./JobDetail";
import { SyncFreshness } from "./SyncFreshness";
import type { WorkItem } from "./contracts";
import {
  businessToday,
  collectRows,
  defaultFilters,
  visibleRows,
  type AttentionFilter,
  type StageFilter,
  type WorkFilters,
  type WorkSort,
} from "./myWorkModel";
import {
  buildQueue,
  byUrgency,
  inView,
  type QueueCategory,
  type QueueRow,
  type QueueView,
  type Target,
} from "./queueModel";
import { QueueTable } from "./QueueTable";
import { stageLabels } from "./stageText";

/**
 * UI-003: a service request is the root of the work, so its section comes first and its supporting work follows in
 * workflow order. The order is fixed; counts, urgency and filters never move a section.
 */
const categories: { key: QueueCategory; title: string }[] = [
  { key: "requests", title: "Service requests" },
  { key: "appointments", title: "Scheduled visits and assessments" },
  { key: "preparation", title: "Quotes to prepare" },
  { key: "quotes", title: "Quote follow-up and jobs" },
  { key: "invoicing", title: "Invoicing" },
];
const views: { key: QueueView; label: string }[] = [
  { key: "ALL", label: "All work" },
  { key: "ACTION", label: "Needs action" },
  { key: "TODAY", label: "Today's appointments" },
  { key: "OVERDUE", label: "Overdue" },
  { key: "BLOCKED", label: "Blocked" },
  { key: "LATER", label: "Upcoming or waiting" },
];
const stageOptions = Object.entries(stageLabels) as [WorkItem["stage"], string][];
const attentionOptions: { value: AttentionFilter; label: string }[] = [
  { value: "ANY", label: "Any" },
  { value: "FLAGGED", label: "Flagged for attention" },
  { value: "LATE", label: "Late" },
  { value: "NONE", label: "No flags" },
];
const sortOptions: { value: WorkSort; label: string }[] = [
  { value: "PRIORITY", label: "Priority" },
  { value: "OVERDUE", label: "Most overdue" },
  { value: "FOLLOW_UP", label: "Follow-up date" },
  { value: "TIME_IN_STAGE", label: "Time in stage" },
];
/** Below this width the list becomes cards; the table is used from tablet width upward. */
const compactQuery = "(width < 48rem)";

export function MyWork({
  api,
  entity,
  entities,
  profile,
  onDirty,
  onAccessDenied,
  onSelectEntity,
  onOpenVworkJob,
  onOpenSchedule,
  showPreparation = true,
  showSync = true,
  quoteReadOnly = false,
}: {
  api: DashboardApi;
  entity: Entity | null;
  entities: Entity[];
  profile: Profile;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
  onSelectEntity(id: string): void;
  onOpenVworkJob(entityId: string, vworkJobId: string): void;
  onOpenSchedule?(entityId: string, entryId: string): void;
  showPreparation?: boolean;
  showSync?: boolean;
  quoteReadOnly?: boolean;
}) {
  const [selection, setSelection] = useState<{ item: WorkItem; wasAll: boolean } | null>(null);
  const [filters, setFilters] = useState<WorkFilters>(defaultFilters);
  const [view, setView] = useState<QueueView>("ALL");
  const restore = useRef<string | null>(null);
  const [previousEntity, setPreviousEntity] = useState(entity?.id ?? null);
  const ids = useId();
  const authorised = useMemo(() => entities.map((item) => item.id), [entities]);
  const entityId = entity?.id ?? null;
  if (previousEntity !== entityId) {
    setPreviousEntity(entityId);
    if (selection && entityId !== selection.item.entityId) setSelection(null);
  }
  const key = JSON.stringify([profile.subject, profile.role, entityId, authorised]);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.myWork(entityId, authorised, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, authorised, onAccessDenied],
  );
  const resource = useResource(key, load);
  useRefreshOnSync(resource.revalidate, entityId);
  const requestNavigation = useContext(RequestNavigationContext);
  const requestWork = useRequestWork(
    api,
    profile.subject,
    entityId,
    onAccessDenied,
    !!requestNavigation,
  );
  useRefreshOnSync(requestWork.revalidate, entityId);
  const assigned = useAssignedSchedule(
    api,
    profile.subject,
    entityId,
    authorised,
    onAccessDenied,
    !!onOpenSchedule,
  );
  const preparation = usePreparationWork(
    api,
    profile.subject,
    entityId,
    authorised,
    onAccessDenied,
    !!onOpenSchedule && showPreparation,
  );
  useEffect(() => {
    if (!selection && resource.status === "success" && restore.current) {
      document.getElementById(`mywork-action-${restore.current}`)?.focus();
      restore.current = null;
    }
  }, [resource.status, resource.data, selection]);
  const data = resource.data;
  const quoteRows = useMemo(() => (data ? collectRows(data) : []), [data]);
  const shownQuotes = useMemo(() => visibleRows(quoteRows, filters), [quoteRows, filters]);
  const compact = useMediaQuery(compactQuery);
  const narrow = useMediaQuery("(width < 75rem)");
  const chosen =
    selection && entityId === selection.item.entityId
      ? entities.find((e) => e.id === selection.item.entityId)
      : undefined;
  if (selection && chosen)
    return (
      <JobDetail
        readOnly={quoteReadOnly}
        key={`${profile.subject}:${profile.role}:${chosen.id}:${selection.item.id}`}
        api={api}
        entity={chosen}
        profile={profile}
        itemId={selection.item.id}
        onDirty={onDirty}
        onAccessDenied={onAccessDenied}
        onChanged={resource.refresh}
        backLabel="Back to My Work"
        focusFollowUp={selection.item.nextAction === "FOLLOW_UP"}
        onOpenVworkJob={(jobId) => onOpenVworkJob(chosen.id, jobId)}
        onBack={() => {
          restore.current = selection.item.id;
          if (selection.wasAll) onSelectEntity("__all__");
          setSelection(null);
        }}
      />
    );
  function open(item: WorkItem) {
    if (!entities.some((candidate) => candidate.id === item.entityId)) return;
    setSelection({ item, wasAll: entityId === null });
    if (entityId !== item.entityId) onSelectEntity(item.entityId);
  }
  const update = (patch: Partial<WorkFilters>) =>
    setFilters((current) => ({ ...current, ...patch }));
  const quoteFiltersActive =
    filters.stage !== defaultFilters.stage ||
    filters.attention !== defaultFilters.attention ||
    filters.sort !== defaultFilters.sort;
  const filtersActive = quoteFiltersActive || view !== "ALL";
  const clearFilters = () => {
    setFilters(defaultFilters);
    setView("ALL");
  };
  const scopeName = entity?.displayName ?? "All entities";

  const queue = buildQueue({
    requests: (requestNavigation ? (requestWork.data?.items ?? []) : []).filter(
      (item) => authorised.includes(item.entityId) && (!entityId || item.entityId === entityId),
    ),
    links: requestWork.data?.links ?? [],
    appointments: assigned.entries,
    preparation: preparation.tasks,
    jobs: data?.vworkJobs ?? [],
    quotes: quoteRows,
    today: businessToday(),
  });
  const quoteOrder = shownQuotes.map((row) => `quote:${row.item.id}`);
  const sectionRows = (category: QueueCategory): QueueRow[] => {
    const rows = queue.filter((row) => row.category === category && inView(row, view));
    if (category !== "quotes") return rows.sort(byUrgency);
    // The quote filters and sort apply to quote work only.
    const kept = rows.filter((row) => quoteOrder.includes(row.key));
    return filters.sort === "PRIORITY"
      ? kept.sort(byUrgency)
      : kept.sort((a, b) => quoteOrder.indexOf(a.key) - quoteOrder.indexOf(b.key));
  };
  const sources = [
    {
      category: "requests" as const,
      resource: requestWork,
      loading: "Loading your service requests…",
      retry: "Retry service requests",
      truncated: requestWork.data?.truncated ? "Open Requests to see the rest." : null,
    },
    {
      category: "appointments" as const,
      resource: assigned.resource,
      loading: "Loading your appointments…",
      retry: "Retry scheduled appointments",
      truncated: assigned.truncated ? "Only the first 500 appointments are shown." : null,
    },
    {
      category: "preparation" as const,
      resource: preparation.resource,
      loading: "Loading quote preparation tasks…",
      retry: "Retry quote preparation tasks",
      truncated: preparation.truncated ? "Only the first 500 tasks are shown." : null,
    },
  ];
  const loading =
    resource.status === "loading" || sources.some((s) => s.resource.status === "loading");
  const failed = !!resource.error || sources.some((s) => !!s.resource.error);
  const sections = categories.map((category) => ({
    ...category,
    rows: sectionRows(category.key),
    source: sources.find((s) => s.category === category.key),
  }));
  const shownCount = sections.reduce((total, section) => total + section.rows.length, 0);

  function openTarget(target: Target) {
    if (target.type === "quote") open(target.item);
    else if (target.type === "request") requestNavigation?.openRequest(target.entityId, target.id);
    else if (target.type === "schedule") onOpenSchedule?.(target.entityId, target.id);
    else onOpenVworkJob(target.entityId, target.id);
  }

  const quoteToolbar =
    quoteRows.length > 0 ? (
      <>
        <div className="work-toolbar">
          <div className="work-field">
            <label htmlFor={`${ids}-stage`}>Workflow stage</label>
            <select
              id={`${ids}-stage`}
              value={filters.stage}
              onChange={(event) => update({ stage: event.target.value as StageFilter })}
            >
              <option value="ALL">All stages</option>
              {stageOptions.map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </div>
          <div className="work-field">
            <label htmlFor={`${ids}-attention`}>Attention status</label>
            <select
              id={`${ids}-attention`}
              value={filters.attention}
              onChange={(event) => update({ attention: event.target.value as AttentionFilter })}
            >
              {attentionOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </div>
          <div className="work-field">
            <label htmlFor={`${ids}-sort`}>Sort by</label>
            <select
              id={`${ids}-sort`}
              value={filters.sort}
              onChange={(event) => update({ sort: event.target.value as WorkSort })}
            >
              {sortOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </div>
          {quoteFiltersActive ? (
            <Button variant="tertiary" onClick={() => setFilters(defaultFilters)}>
              Clear filters
            </Button>
          ) : null}
        </div>
        <p className="work-count" aria-live="polite">
          {filtersActive
            ? `Showing ${sectionRows("quotes").length} of ${quoteRows.length} quote ${quoteRows.length === 1 ? "item" : "items"}`
            : `${quoteRows.length} quote ${quoteRows.length === 1 ? "item" : "items"}`}
        </p>
      </>
    ) : null;

  const header: PageHeaderProps = {
    title: "My Work",
    headingId: "mywork-heading",
    context: (
      <>
        <strong>{scopeName}</strong> · Open work
      </>
    ),
    meta: data ? (
      <p className="page-sync-line">Dashboard updated {formatFetchTime(resource.loadedAt)}</p>
    ) : null,
  };
  return (
    <section aria-labelledby="mywork-heading">
      {entity && showSync ? (
        <SyncFreshness
          api={api}
          entity={entity}
          profile={profile}
          header={{ ...header, meta: undefined }}
          dashboardUpdatedAt={data ? resource.loadedAt : null}
          onAccessDenied={onAccessDenied}
        />
      ) : (
        <PageHeader
          {...header}
          meta={
            <>
              <p className="page-sync-line">
                Select an entity to see its Xero and vWork sync status.
              </p>
              {header.meta}
            </>
          }
        />
      )}
      <div className="mywork-summary" role="group" aria-label="Filter by workload">
        {views
          .filter((tile) => tile.key !== "TODAY" || !!onOpenSchedule)
          .map((tile) => (
            <Button
              key={tile.key}
              className="mywork-tile"
              aria-pressed={view === tile.key}
              onClick={() => setView(tile.key)}
            >
              <span>{tile.label}</span>{" "}
              <strong>{loading ? "…" : queue.filter((row) => inView(row, tile.key)).length}</strong>
            </Button>
          ))}
      </div>
      {failed ? (
        <Notice tone="warning">Some work could not be loaded, so the counts are incomplete.</Notice>
      ) : null}
      {resource.status === "loading" ? <Loading label="Loading your work…" /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry My Work" />
      ) : null}
      {resource.status === "refreshing" ? <p role="status">Refreshing your work…</p> : null}
      {data?.truncated ? (
        <Notice tone="warning">
          Only the first 500 items are shown. Narrow the entity selection to see more.
        </Notice>
      ) : null}
      <div aria-busy={loading || resource.status === "refreshing"}>
        {sections.map(({ key, title, rows, source }) => {
          const status = source?.resource;
          const toolbar = key === "quotes" ? quoteToolbar : null;
          if (!rows.length && !toolbar && !status?.error && status?.status !== "loading")
            return null;
          return (
            <section key={key} className="queue-section" aria-labelledby={`${ids}-${key}`}>
              <h2 id={`${ids}-${key}`}>
                {title}{" "}
                {status?.error || status?.status === "loading" ? null : (
                  <span className="badge neutral">{rows.length}</span>
                )}
              </h2>
              {status?.error ? (
                <Failure error={status.error} onRetry={status.refresh} label={source!.retry} />
              ) : null}
              {status?.status === "loading" ? <p role="status">{source!.loading}</p> : null}
              {toolbar}
              {rows.length ? (
                <QueueTable
                  rows={rows}
                  label={key === "quotes" ? "My work items" : title}
                  caption={`${key === "quotes" ? "My work" : title} · ${scopeName}`}
                  compact={compact}
                  narrow={narrow}
                  canOpenRequest={!!requestNavigation}
                  open={openTarget}
                />
              ) : null}
              {source?.truncated ? <p className="supporting">{source.truncated}</p> : null}
            </section>
          );
        })}
      </div>
      {!loading && !failed && queue.length === 0 ? (
        <Notice>No open work{entity ? ` in ${entity.displayName}` : ""} right now.</Notice>
      ) : !loading && queue.length > 0 && shownCount === 0 ? (
        <Notice>
          No work matches these filters.{" "}
          <Button variant="tertiary" onClick={clearFilters}>
            Clear filters
          </Button>
        </Notice>
      ) : null}
    </section>
  );
}
