import { Button, recordPath, Link } from "../ui/Action";
import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { formatFetchTime } from "../ui/format";
import { useMediaQuery } from "../ui/useMediaQuery";
import { useRefreshOnSync } from "../sync/syncRevision";
import { MarkInvoicedDialog } from "./MarkInvoicedDialog";
import { VworkJobPanel } from "./VworkJobPanel";
import {
  invoicingLabels,
  nextActionLabels,
  noteStatusLabels,
  tabLabels,
  vworkStatuses,
  vworkStatusLabels,
  type InvoicingStatus,
  type Tab,
  type VworkJob,
  type VworkJobQuery,
} from "./contracts";

const tabs = Object.keys(tabLabels) as Tab[];
const initial = (tab: Tab = "ALL"): VworkJobQuery => ({
  tab,
  sort: "UPDATED",
  direction: "DESC",
  page: 1,
  pageSize: 25,
});
type Sort = NonNullable<VworkJobQuery["sort"]>;

/**
 * GL-VJ-02, GL-VJ-04, GL-VJ-06: every vWork job for the entity with its latest vWork status shown apart from its
 * invoicing status, the four invoicing tabs, and single or bulk "Mark as Invoiced".
 */
export function VworkJobs({
  api,
  entity,
  profile,
  target,
  initialTab,
  onTargetShown,
  onRecordChange,
  onAccessDenied,
  onOpenInvoice,
  onOpenQuote,
  onDirty,
  readOnly = false,
  invoiceAccess = "READ_WRITE",
  canReadQuotes = true,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  /** A job to open straight away, from a link on another page. */
  target?: string | null;
  initialTab?: Tab;
  onTargetShown?(): void;
  onRecordChange?(id: string | null): void;
  onAccessDenied(): void;
  onOpenInvoice?(invoiceId: string): void;
  onOpenQuote?(workItemId: string): void;
  onDirty?(value: boolean): void;
  readOnly?: boolean;
  invoiceAccess?: "NO_ACCESS" | "READ_ONLY" | "READ_WRITE";
  canReadQuotes?: boolean;
}) {
  void onDirty;
  const scope = `${profile.subject}:${profile.role}:${entity.id}`;
  const ids = useId();
  const canReadInvoices = invoiceAccess !== "NO_ACCESS";
  const canManage =
    !readOnly &&
    invoiceAccess === "READ_WRITE" &&
    (profile.role === "DIRECTOR" || profile.role === "FINANCIAL_ADMIN");
  const compact = useMediaQuery("(width < 48rem)");
  const [state, setState] = useState(() => ({
    scope,
    query: initial(canReadInvoices ? initialTab : "ALL"),
    search: "",
  }));
  const [picked, setPicked] = useState<{ scope: string; ids: string[] }>({ scope, ids: [] });
  const [open, setOpen] = useState<{ scope: string; id: string } | null>(
    target ? { scope, id: target } : null,
  );
  const [confirming, setConfirming] = useState<VworkJob[] | null>(null);
  const trigger = useRef<HTMLButtonElement | null>(null);
  if (state.scope !== scope) {
    setState({ scope, query: initial(canReadInvoices ? initialTab : "ALL"), search: "" });
    setOpen(null);
  }
  const selectedIds = picked.scope === scope ? picked.ids : [];
  useEffect(() => {
    if (target) {
      setOpen({ scope, id: target });
      onTargetShown?.();
    }
    // Only a new link target opens a job; later renders must not reopen a closed one.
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
        return await api.vworkJobs(entity.id, state.query, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, state.query, onAccessDenied],
  );
  const resource = useResource(JSON.stringify([scope, state.query]), load, state.scope === scope);
  useRefreshOnSync(resource.revalidate, entity.id);
  const loadOwners = useCallback((signal: AbortSignal) => api.staff(signal), [api]);
  const owners = useResource(`vwork-owners:${profile.subject}`, loadOwners, canManage);

  const items = useMemo(() => resource.data?.items ?? [], [resource.data]);
  const pageIds = useMemo(() => items.map((job) => job.id), [items]);
  const selectedOnPage = pageIds.filter((id) => selectedIds.includes(id));
  const allOnPage = pageIds.length > 0 && selectedOnPage.length === pageIds.length;
  const someOnPage = selectedOnPage.length > 0 && !allOnPage;
  const headerBox = useRef<HTMLInputElement>(null);
  useEffect(() => {
    if (headerBox.current) headerBox.current.indeterminate = someOnPage;
  }, [someOnPage]);
  const setSelected = (next: string[]) => setPicked({ scope, ids: next });
  const toggle = (id: string) =>
    setSelected(
      selectedIds.includes(id) ? selectedIds.filter((x) => x !== id) : [...selectedIds, id],
    );
  const togglePage = () =>
    setSelected(
      allOnPage
        ? selectedIds.filter((id) => !pageIds.includes(id))
        : [...new Set([...selectedIds, ...pageIds])],
    );
  const change = (patch: Partial<VworkJobQuery>) => {
    setSelected([]);
    setState((current) => ({ ...current, query: { ...current.query, ...patch, page: 1 } }));
  };
  const goTo = (page: number) => {
    setSelected([]);
    setState((current) => ({ ...current, query: { ...current.query, page } }));
  };
  const sort = (field: Sort) =>
    change({
      sort: field,
      direction: state.query.sort === field && state.query.direction === "ASC" ? "DESC" : "ASC",
    });
  const page = state.query.page ?? 1;
  const filtered = Boolean(
    state.query.search || state.query.vworkStatus || state.query.invoicingStatus,
  );
  const selectedJobs = items.filter((job) => selectedIds.includes(job.id));

  const shownId = onRecordChange ? (target ?? null) : open?.scope === scope ? open.id : null;
  if (shownId)
    return (
      <VworkJobPanel
        readOnly={readOnly}
        invoiceReadOnly={invoiceAccess !== "READ_WRITE"}
        canReadQuotes={canReadQuotes}
        key={`${scope}:${shownId}`}
        api={api}
        profile={profile}
        entityId={entity.id}
        jobId={shownId}
        owners={owners.data ?? []}
        onChanged={resource.refresh}
        onAccessDenied={onAccessDenied}
        onOpenInvoice={onOpenInvoice}
        onOpenQuote={onOpenQuote}
        onBack={() => {
          if (onRecordChange) onRecordChange(null);
          else setOpen(null);
          requestAnimationFrame(() => trigger.current?.focus());
        }}
      />
    );

  const name = (job: VworkJob) => job.reference || `vWork job ${job.id}`;
  const openJob = (job: VworkJob) => (
    <Button
      className="row-title"
      onClick={(event) => {
        trigger.current = event.currentTarget;
        if (onRecordChange) onRecordChange(job.id);
        else setOpen({ scope, id: job.id });
      }}
    >
      {name(job)}
    </Button>
  );
  const check = (job: VworkJob) =>
    canManage ? (
      <input
        type="checkbox"
        aria-label={`Select ${name(job)}`}
        checked={selectedIds.includes(job.id)}
        onChange={() => toggle(job.id)}
      />
    ) : null;
  const statusBadge = (job: VworkJob) => (
    <span
      className={`badge ${job.invoicingStatus === "INVOICED" ? "success" : job.invoicingStatus === "NEEDS_REVIEW" ? "warning" : "information"}`}
    >
      {job.invoicingStatus === "RESTRICTED"
        ? "Not available"
        : (invoicingLabels[job.invoicingStatus as InvoicingStatus] ?? job.invoicingStatus)}
    </span>
  );
  const noteText = (job: VworkJob) =>
    job.note ? (noteStatusLabels[job.note.status] ?? job.note.status) : "—";
  const heading = (text: string, field: Sort) => (
    <th
      scope="col"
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
  const links = (job: VworkJob) => (
    <>
      {job.quote ? (
        onOpenQuote ? (
          <Link
            href={recordPath("jobs", entity.id, job.quote!.workItemId)}
            onNavigate={() => onOpenQuote(job.quote!.workItemId)}
          >
            {job.quote.quoteNumber}
          </Link>
        ) : (
          job.quote.quoteNumber
        )
      ) : (
        "—"
      )}
    </>
  );
  const invoiceLink = (job: VworkJob) =>
    job.invoice ? (
      onOpenInvoice ? (
        <Link
          href={recordPath("invoices", entity.id, job.invoice!.xeroInvoiceId)}
          onNavigate={() => onOpenInvoice(job.invoice!.xeroInvoiceId)}
        >
          {job.invoice.number || "Invoice"}
        </Link>
      ) : (
        (job.invoice.number ?? "Invoice")
      )
    ) : (
      "—"
    );

  function table() {
    return (
      <div className="data-grid-scroll" role="region" aria-label="vWork jobs table" tabIndex={0}>
        <table className="data-grid">
          <caption>vWork jobs · {entity.displayName}</caption>
          <thead>
            <tr>
              {canManage ? (
                <th scope="col">
                  <input
                    ref={headerBox}
                    type="checkbox"
                    aria-label="Select all jobs on this page"
                    aria-checked={someOnPage ? "mixed" : allOnPage}
                    checked={allOnPage}
                    onChange={togglePage}
                  />
                </th>
              ) : null}
              {heading("Reference", "REFERENCE")}
              {heading("Customer", "CUSTOMER")}
              <th scope="col">Description</th>
              <th scope="col">Entity</th>
              <th scope="col">vWork status</th>
              {heading("Scheduled", "SCHEDULED_START")}
              {heading("Completed", "COMPLETED_AT")}
              <th scope="col">Quote</th>
              <th scope="col">Invoice</th>
              <th scope="col">Invoicing status</th>
              <th scope="col">Assigned to</th>
              <th scope="col">Next action</th>
              <th scope="col">Note sync</th>
            </tr>
          </thead>
          <tbody>
            {items.map((job) => (
              <tr
                key={job.id}
                className={selectedIds.includes(job.id) ? "selected-row" : undefined}
              >
                {canManage ? <td>{check(job)}</td> : null}
                <th scope="row">{openJob(job)}</th>
                <td className="wrap">{job.customerName || "Not recorded"}</td>
                <td className="wrap">{job.description || "—"}</td>
                <td>{job.entityName}</td>
                <td>{vworkStatusLabels[job.vworkStatus] ?? job.vworkStatus}</td>
                <td>{job.scheduledStart ? formatFetchTime(job.scheduledStart) : "—"}</td>
                <td>{job.completedAt ? formatFetchTime(job.completedAt) : "—"}</td>
                <td>{links(job)}</td>
                <td>{invoiceLink(job)}</td>
                <td>{statusBadge(job)}</td>
                <td>{job.owner?.displayName ?? "Unassigned"}</td>
                <td>
                  {job.nextAction ? (nextActionLabels[job.nextAction] ?? job.nextAction) : "—"}
                </td>
                <td>{noteText(job)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    );
  }
  function cards() {
    return (
      <ul className="work-cards" aria-label="vWork jobs">
        {items.map((job) => (
          <li key={job.id}>
            <article className="card work-card">
              <h3>
                {check(job)} {openJob(job)}
              </h3>
              <p>{job.customerName || "Customer not recorded"}</p>
              <p className="supporting">
                {job.entityName} · vWork: {vworkStatusLabels[job.vworkStatus] ?? job.vworkStatus}
              </p>
              <p>{statusBadge(job)}</p>
              <dl className="mywork-facts">
                <div>
                  <dt>Quote</dt>
                  <dd>{links(job)}</dd>
                </div>
                <div>
                  <dt>Invoice</dt>
                  <dd>{invoiceLink(job)}</dd>
                </div>
                <div>
                  <dt>Assigned to</dt>
                  <dd>{job.owner?.displayName ?? "Unassigned"}</dd>
                </div>
                <div>
                  <dt>Next action</dt>
                  <dd>
                    {job.nextAction ? (nextActionLabels[job.nextAction] ?? job.nextAction) : "—"}
                  </dd>
                </div>
                <div>
                  <dt>Note sync</dt>
                  <dd>{noteText(job)}</dd>
                </div>
              </dl>
            </article>
          </li>
        ))}
      </ul>
    );
  }

  return (
    <section aria-labelledby="vwork-jobs-heading">
      <header className="page-header">
        <div className="page-heading">
          <h1 id="vwork-jobs-heading">vWork jobs</h1>
          <p className="supporting">
            <strong>{entity.displayName}</strong> · Every job, its latest vWork status and its
            invoicing
          </p>
          {resource.loadedAt ? (
            <p className="page-sync-line">Dashboard updated {formatFetchTime(resource.loadedAt)}</p>
          ) : null}
        </div>
      </header>
      <div role="tablist" aria-label="Job views" className="tabs">
        {(canReadInvoices ? tabs : ["ALL" as Tab]).map((tab) => (
          <Button
            key={tab}
            id={`${ids}-tab-${tab}`}
            role="tab"
            aria-selected={state.query.tab === tab}
            aria-controls={`${ids}-panel`}
            onClick={() => change({ tab })}
          >
            {tabLabels[tab]}
          </Button>
        ))}
      </div>
      <div className="work-toolbar">
        <div className="work-field">
          <label htmlFor={`${ids}-search`}>Search jobs</label>
          <input
            id={`${ids}-search`}
            type="search"
            value={state.search}
            maxLength={200}
            onChange={(event) =>
              setState((current) => ({ ...current, search: event.target.value }))
            }
          />
        </div>
        <div className="work-field">
          <label htmlFor={`${ids}-vwork`}>vWork status</label>
          <select
            id={`${ids}-vwork`}
            value={state.query.vworkStatus ?? ""}
            onChange={(event) => change({ vworkStatus: event.target.value || undefined })}
          >
            <option value="">All statuses</option>
            {vworkStatuses.map((status) => (
              <option key={status} value={status}>
                {vworkStatusLabels[status]}
              </option>
            ))}
          </select>
        </div>
        {canReadInvoices ? (
          <div className="work-field">
            <label htmlFor={`${ids}-invoicing`}>Invoicing status</label>
            <select
              id={`${ids}-invoicing`}
              value={state.query.invoicingStatus ?? ""}
              onChange={(event) =>
                change({
                  invoicingStatus: (event.target.value || undefined) as InvoicingStatus | undefined,
                })
              }
            >
              <option value="">All invoicing statuses</option>
              {(Object.keys(invoicingLabels) as InvoicingStatus[]).map((status) => (
                <option key={status} value={status}>
                  {invoicingLabels[status]}
                </option>
              ))}
            </select>
          </div>
        ) : null}
        {filtered || state.search ? (
          <Button
            variant="tertiary"
            onClick={() => {
              setSelected([]);
              setState({ scope, query: initial(state.query.tab), search: "" });
            }}
          >
            Clear filters
          </Button>
        ) : null}
      </div>
      {canManage ? (
        <div className="bulk-bar" role="region" aria-label="Bulk actions">
          <p aria-live="polite">
            {selectedIds.length} {selectedIds.length === 1 ? "job" : "jobs"} selected
          </p>
          <Button
            variant="primary"
            disabled={selectedJobs.length === 0}
            onClick={() => setConfirming(selectedJobs)}
          >
            Mark as Invoiced
          </Button>
          {selectedIds.length ? (
            <Button variant="tertiary" onClick={() => setSelected([])}>
              Clear selection
            </Button>
          ) : null}
        </div>
      ) : null}
      <div id={`${ids}-panel`} role="tabpanel" aria-labelledby={`${ids}-tab-${state.query.tab}`}>
        {resource.status === "loading" ? <Loading label="Loading jobs…" /> : null}
        {resource.error ? (
          <Failure error={resource.error} onRetry={resource.refresh} label="Retry jobs" />
        ) : null}
        {resource.status === "refreshing" ? <p role="status">Refreshing jobs…</p> : null}
        {resource.data ? (
          <div aria-busy={resource.status === "refreshing"}>
            <p className="work-count" aria-live="polite">
              {resource.data.itemCount} {resource.data.itemCount === 1 ? "job" : "jobs"} found
            </p>
            {resource.data.itemCount === 0 ? (
              <Notice>
                {filtered || state.query.tab !== "ALL"
                  ? "No jobs match this view. Change the tab or clear filters to see more."
                  : "No vWork jobs have been synced for this entity yet."}
              </Notice>
            ) : null}
            {items.length ? (compact ? cards() : table()) : null}
            <nav className="work-pagination" aria-label="Jobs pagination">
              <Button
                variant="icon"
                aria-label="Previous page"
                title="Previous page"
                disabled={page <= 1}
                onClick={() => goTo(page - 1)}
              >
                ‹
              </Button>
              <span>
                Page {page} of {Math.max(1, resource.data.pageCount)}
              </span>
              <Button
                variant="icon"
                aria-label="Next page"
                title="Next page"
                disabled={page >= resource.data.pageCount}
                onClick={() => goTo(page + 1)}
              >
                ›
              </Button>
            </nav>
          </div>
        ) : null}
      </div>
      {confirming ? (
        <MarkInvoicedDialog
          api={api}
          entityId={entity.id}
          jobs={confirming}
          onAccessDenied={onAccessDenied}
          onFinished={() => {
            setSelected([]);
            resource.refresh();
          }}
          onClose={() => setConfirming(null)}
        />
      ) : null}
    </section>
  );
}
