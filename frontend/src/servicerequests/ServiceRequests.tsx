import { Button, Link, recordPath } from "../ui/Action";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { PageHeader } from "../ui/PageHeader";
import { useMediaQuery } from "../ui/useMediaQuery";
import type {
  RequestCounts,
  RequestFilter,
  RequestSort,
  RequestStatus,
  RequestSummary,
  SortDirection,
} from "./contracts";
import { DeleteRequestDialog } from "./DeleteRequestDialog";
import { ServiceRequestDetail, type RequestRecordHandlers } from "./ServiceRequestDetail";
import { NewRequestButton } from "./NewRequestButton";
import { ServiceRequestForm } from "./ServiceRequestForm";
import { actionLabels, flagLabels, otherWork, statusLabels, waitingText, who } from "./text";
import "./serviceRequests.css";
import { Announce } from "../ui/toast/Toaster";

type CountKey = "open" | "needsMe" | "unassigned" | "overdue";
const tiles: { key: RequestFilter; label: string; count?: CountKey }[] = [
  { key: "OPEN", label: "Open", count: "open" },
  { key: "NEEDS_ME", label: "Needs me", count: "needsMe" },
  { key: "UNASSIGNED", label: "Unassigned", count: "unassigned" },
  { key: "OVERDUE", label: "Overdue", count: "overdue" },
  { key: "CLOSED", label: "Closed" },
  { key: "ALL", label: "All" },
];

type Order = { sort: RequestSort; direction: SortDirection };
const defaultOrder: Order = { sort: "WAITING", direction: "DESC" };
/** The choices on small screens, where there are no column headers to press. */
const orderOptions: (Order & { label: string })[] = [
  { ...defaultOrder, label: "Waiting longest" },
  { sort: "WAITING", direction: "ASC", label: "Recently changed" },
  { sort: "CUSTOMER", direction: "ASC", label: "Customer, A to Z" },
  { sort: "CUSTOMER", direction: "DESC", label: "Customer, Z to A" },
  { sort: "REFERENCE", direction: "DESC", label: "Reference, highest first" },
  { sort: "REFERENCE", direction: "ASC", label: "Reference, lowest first" },
];
/** The server returns this many requests per page. */
const pageSize = 50;
const requestAction = () => document.querySelector<HTMLElement>(".new-request-button");

/** A chargeable visit is information for invoicing; every other flag means someone has to act. */
const needsAttention = (request: RequestSummary) =>
  request.flags.some((flag) => flag !== "CHARGEABLE_VISIT");

function flags(request: RequestSummary) {
  return request.flags.length ? (
    <span className="status-group request-flags">
      {request.flags.map((flag) => (
        <span key={flag} className={`badge ${flag === "OVERDUE" ? "error" : "warning"}`}>
          {flagLabels[flag]}
        </span>
      ))}
    </span>
  ) : null;
}

export function ServiceRequests({
  api,
  profile,
  entity,
  entities,
  target,
  onTargetShown,
  onRecordChange,
  onDirty,
  onAccessDenied,
  readOnly = false,
  globalCreateAction = false,
  initialCreate = false,
  onCreateShown,
  ...records
}: {
  api: DashboardApi;
  profile: Profile;
  /** null shows every authorised entity. */
  entity: Entity | null;
  entities: Entity[];
  /** A request another page asked to open. */
  target?: string | null;
  onTargetShown?(): void;
  onRecordChange?(id: string | null, entityId?: string): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
  readOnly?: boolean;
  globalCreateAction?: boolean;
  initialCreate?: boolean;
  onCreateShown?(): void;
} & RequestRecordHandlers) {
  const ids = useId();
  const [localOpen, setOpen] = useState<string | null>(target ?? null);
  const open = onRecordChange ? (target ?? null) : localOpen;
  const [creating, setCreating] = useState(initialCreate);
  useEffect(() => {
    if (initialCreate) onCreateShown?.();
  }, [initialCreate, onCreateShown]);
  const [created, setCreated] = useState<{ id: string; reference: string; note?: string } | null>(
    null,
  );
  const [deleting, setDeleting] = useState<RequestSummary | null>(null);
  const [deleted, setDeleted] = useState("");
  const [filter, setFilter] = useState<RequestFilter>("OPEN");
  const [status, setStatus] = useState<RequestStatus | "">("");
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
  const [order, setOrder] = useState<Order>(defaultOrder);
  const [page, setPage] = useState(1);
  const [shownTarget, setShownTarget] = useState(target ?? null);
  if (target && target !== shownTarget) {
    setShownTarget(target);
    setOpen(target);
  }
  useEffect(() => {
    if (target) onTargetShown?.();
  }, [target, onTargetShown]);
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(text.trim());
      setPage(1);
    }, 300);
    return () => clearTimeout(timer);
  }, [text]);

  const entityId = entity?.id ?? null;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.list(
          { entityId, filter, status, search, page, ...order },
          signal,
        );
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, filter, status, search, page, order, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify([
      "service-requests",
      profile.subject,
      profile.role,
      entityId,
      filter,
      status,
      search,
      page,
      order,
    ]),
    load,
    !open,
  );
  useRefreshOnSync(resource.revalidate, entityId);
  const focusAfterClose = useRef(false);
  useEffect(() => {
    if (creating || !focusAfterClose.current) return;
    const active = document.activeElement;
    if (active === document.body || active?.classList.contains("new-request-button")) {
      requestAction()?.focus();
      if (resource.status === "loading") return;
    }
    focusAfterClose.current = false;
  }, [creating, resource.status]);
  const compact = useMediaQuery("(width < 48rem)");
  const canCreate = !readOnly && profile.role !== "STANDARD_USER" && entities.length > 0;
  // The server enforces this; a Standard User is simply not offered it.
  const canDelete = !readOnly && profile.role !== "STANDARD_USER";
  const data = resource.data;

  // The tile counts stay put while another filter loads, so the tiles do not jump.
  const countScope = `${profile.subject}:${entityId}`;
  const [lastCounts, setLastCounts] = useState<{ scope: string; counts: RequestCounts } | null>(
    null,
  );
  if (data && data.counts !== lastCounts?.counts)
    setLastCounts({ scope: countScope, counts: data.counts });
  const counts =
    data?.counts ??
    (!resource.error && lastCounts?.scope === countScope ? lastCounts.counts : undefined);

  // Back from a request puts focus on its row again.
  const returnTo = useRef<string | null>(null);
  useEffect(() => {
    if (open || resource.status !== "success" || !returnTo.current) return;
    document.getElementById(`request-open-${returnTo.current}`)?.focus();
    returnTo.current = null;
  }, [open, resource.status]);

  // The deleted row, and whatever opened its dialog, are gone, so focus moves to the confirmation.
  const confirmation = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (deleted && !open) confirmation.current?.focus();
  }, [deleted, open]);

  function show(id: string, entityId = entity?.id) {
    setDeleted("");
    setCreated(null);
    if (onRecordChange) onRecordChange(id, entityId);
    else setOpen(id);
  }

  if (open)
    return (
      <ServiceRequestDetail
        readOnly={readOnly}
        key={open}
        api={api}
        profile={profile}
        entities={entities}
        requestId={open}
        notice={
          created?.id === open
            ? `${created.reference} created.${created.note ? ` ${created.note}` : ""}`
            : undefined
        }
        onBack={() => {
          returnTo.current = open;
          setCreated(null);
          if (onRecordChange) onRecordChange(null);
          else setOpen(null);
        }}
        onDeleted={(reference) => {
          returnTo.current = null;
          setCreated(null);
          setLastCounts(null);
          setDeleted(reference);
          if (onRecordChange) onRecordChange(null);
          else setOpen(null);
        }}
        onOpenRequest={show}
        onDirty={onDirty}
        onAccessDenied={onAccessDenied}
        {...records}
      />
    );

  const filtered = filter !== "OPEN" || status !== "" || text !== "";
  function clearFilters() {
    setFilter("OPEN");
    setStatus("");
    setText("");
    setSearch("");
    setPage(1);
  }
  function sortBy(sort: RequestSort) {
    setOrder((current) => ({
      sort,
      direction:
        current.sort === sort
          ? current.direction === "ASC"
            ? "DESC"
            : "ASC"
          : sort === "WAITING"
            ? "DESC"
            : "ASC",
    }));
    setPage(1);
  }
  const heading = (label: string, sort: RequestSort) => (
    <th
      scope="col"
      aria-sort={
        order.sort === sort ? (order.direction === "ASC" ? "ascending" : "descending") : undefined
      }
    >
      <Button className="sort-button" onClick={() => sortBy(sort)}>
        {label}
        {order.sort === sort ? (order.direction === "ASC" ? " ↑" : " ↓") : ""}
      </Button>
    </th>
  );
  const requestLink = (request: RequestSummary) => (
    <Link
      href={recordPath("requests", request.entityId, request.id)}
      id={`request-open-${request.id}`}
      className="row-title"
      aria-label={`Open ${request.reference}`}
      onNavigate={() => show(request.id, request.entityId)}
    >
      {request.reference}
    </Link>
  );
  const nextAction = (request: RequestSummary, className: string) =>
    request.nextAction === "NONE" ? (
      <span className="supporting">{actionLabels.NONE}</span>
    ) : (
      <Button
        className={className}
        aria-label={`${actionLabels[request.nextAction]} for ${request.reference}`}
        onClick={() => show(request.id, request.entityId)}
      >
        {actionLabels[request.nextAction]}
      </Button>
    );
  const deleteButton = (request: RequestSummary) =>
    canDelete ? (
      <Button
        variant="text"
        destructive
        aria-label={`Delete ${request.reference}`}
        onClick={() => {
          setDeleted("");
          setDeleting(request);
        }}
      >
        Delete
      </Button>
    ) : null;
  const holder = (request: RequestSummary) =>
    request.status !== "CLOSED" && request.actionOwner?.id === profile.subject ? (
      <span className="badge information">You</span>
    ) : (
      who(request)
    );

  const first = (page - 1) * pageSize + 1;
  const countText = !data?.items.length
    ? null
    : page === 1 && !data.more
      ? `${data.items.length} ${data.items.length === 1 ? "request" : "requests"}`
      : `Requests ${first}–${first + data.items.length - 1}${data.more ? " · more on the next page" : ""}`;

  return (
    <section aria-labelledby="requests-heading">
      <PageHeader
        title="Requests"
        headingId="requests-heading"
        context={
          <>
            <strong>{entity?.displayName ?? "All entities"}</strong> · Service requests from first
            call to payment
          </>
        }
        actions={
          canCreate && !globalCreateAction && (filtered || !data || data.items.length > 0) ? (
            <NewRequestButton onClick={() => setCreating(true)} />
          ) : null
        }
      />
      <div className="mywork-summary request-summary" role="group" aria-label="Filter requests">
        {tiles.map((tile) => (
          <Button
            key={tile.key}
            className="mywork-tile"
            aria-pressed={filter === tile.key}
            onClick={() => {
              setFilter(tile.key);
              setPage(1);
            }}
          >
            <span>{tile.label}</span>{" "}
            {tile.count && counts ? <strong>{counts[tile.count]}</strong> : null}
          </Button>
        ))}
      </div>
      <div className="work-toolbar">
        <div className="work-field request-search">
          <label htmlFor={`${ids}-search`}>Search requests</label>
          <input
            id={`${ids}-search`}
            type="search"
            maxLength={100}
            placeholder="Customer, reference or site"
            value={text}
            onChange={(event) => setText(event.target.value)}
          />
        </div>
        <div className="work-field">
          <label htmlFor={`${ids}-status`}>Status</label>
          <select
            id={`${ids}-status`}
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as RequestStatus | "");
              setPage(1);
            }}
          >
            <option value="">Any status</option>
            {Object.entries(statusLabels).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </div>
        {compact ? (
          <div className="work-field">
            <label htmlFor={`${ids}-sort`}>Sort by</label>
            <select
              id={`${ids}-sort`}
              value={`${order.sort}:${order.direction}`}
              onChange={(event) => {
                const [sort, direction] = event.target.value.split(":");
                setOrder({ sort: sort as RequestSort, direction: direction as SortDirection });
                setPage(1);
              }}
            >
              {orderOptions.map((option) => (
                <option key={option.label} value={`${option.sort}:${option.direction}`}>
                  {option.label}
                </option>
              ))}
            </select>
          </div>
        ) : null}
        {filtered ? (
          <Button variant="tertiary" onClick={clearFilters}>
            Clear filters
          </Button>
        ) : null}
      </div>
      {resource.status === "loading" ? <Loading label="Loading requests…" /> : null}
      {resource.status === "refreshing" ? <p role="status">Refreshing requests…</p> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry requests" />
      ) : null}
      {deleted ? (
        <div ref={confirmation} tabIndex={-1}>
          <Announce message={`${deleted} deleted.`} />
        </div>
      ) : null}
      <p className="work-count" aria-live="polite">
        {countText}
      </p>
      {data && !data.items.length ? (
        <Notice>
          {filtered
            ? "No requests match these filters. Clear filters to see all open requests."
            : "No open requests."}
          {!filtered && canCreate && !globalCreateAction ? (
            <div className="request-empty-action">
              <NewRequestButton onClick={() => setCreating(true)} />
            </div>
          ) : null}
        </Notice>
      ) : null}
      {data?.items.length ? (
        <div aria-busy={resource.status === "refreshing"}>
          {compact ? (
            <ul className="mywork-cards" aria-label="Service requests">
              {data.items.map((request) => (
                <li key={request.id}>
                  <article
                    className={`card mywork-card${needsAttention(request) ? " urgent" : ""}`}
                  >
                    <div className="mywork-card-head">
                      <h2 className="request-card-title">{requestLink(request)}</h2>
                      <span className="badge information">{statusLabels[request.status]}</span>
                    </div>
                    <p>
                      <strong>{request.customerName}</strong>
                    </p>
                    <p className="request-issue">{request.issueDescription}</p>
                    <p className="supporting">
                      {request.siteAddress} · {request.entityName}
                    </p>
                    {flags(request)}
                    <dl className="mywork-facts">
                      <div>
                        <dt>With</dt>
                        <dd>{holder(request)}</dd>
                      </div>
                      <div>
                        <dt>In status</dt>
                        <dd>{waitingText(request.daysInStatus)}</dd>
                      </div>
                      {otherWork(request) ? (
                        <div>
                          <dt>Also open</dt>
                          <dd>{otherWork(request)}</dd>
                        </div>
                      ) : null}
                    </dl>
                    {nextAction(request, "mywork-action")}
                    {deleteButton(request)}
                  </article>
                </li>
              ))}
            </ul>
          ) : (
            <div
              className="data-grid-scroll"
              role="region"
              aria-label="Service requests"
              tabIndex={0}
            >
              <table className="data-grid request-grid">
                <caption>Service requests · {entity?.displayName ?? "All entities"}</caption>
                <thead>
                  <tr>
                    {heading("Request", "REFERENCE")}
                    {heading("Customer", "CUSTOMER")}
                    <th scope="col">Status</th>
                    <th scope="col">Next action</th>
                    <th scope="col">With</th>
                    {heading("In status", "WAITING")}
                    {canDelete ? (
                      <th scope="col">
                        <span className="visually-hidden">Actions</span>
                      </th>
                    ) : null}
                  </tr>
                </thead>
                <tbody>
                  {data.items.map((request) => (
                    <tr key={request.id} className={needsAttention(request) ? "urgent" : undefined}>
                      <th scope="row">
                        {requestLink(request)}
                        <span className="supporting">{request.entityName}</span>
                      </th>
                      <td className="wrap">
                        <strong>{request.customerName}</strong>
                        <span className="request-issue">{request.issueDescription}</span>
                        <span className="supporting">{request.siteAddress}</span>
                      </td>
                      <td className="badges">
                        <span className="badge information">{statusLabels[request.status]}</span>
                        {otherWork(request) ? (
                          <span className="supporting">{otherWork(request)}</span>
                        ) : null}
                      </td>
                      <td className="wrap">
                        {nextAction(request, "row-action")}
                        {flags(request)}
                      </td>
                      <td>{holder(request)}</td>
                      <td>{waitingText(request.daysInStatus)}</td>
                      {canDelete ? <td>{deleteButton(request)}</td> : null}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ) : null}
      {data && (page > 1 || data.more) ? (
        <nav className="work-pagination" aria-label="Requests pagination">
          <Button
            variant="icon"
            aria-label="Previous page"
            title="Previous page"
            disabled={page === 1}
            onClick={() => setPage((p) => p - 1)}
          >
            ‹
          </Button>
          <span>Page {page}</span>
          <Button
            variant="icon"
            aria-label="Next page"
            title="Next page"
            disabled={!data.more}
            onClick={() => setPage((p) => p + 1)}
          >
            ›
          </Button>
        </nav>
      ) : null}
      {!readOnly && deleting ? (
        <DeleteRequestDialog
          api={api}
          request={deleting}
          onClose={() => setDeleting(null)}
          onDeleted={(reference) => {
            setDeleting(null);
            setCreated(null);
            setDeleted(reference);
            // Removing the only row of a later page would leave it empty.
            if (page > 1 && data?.items.length === 1) setPage(page - 1);
            else resource.refresh();
          }}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
      {!readOnly && creating ? (
        <ServiceRequestForm
          api={api}
          entities={entities}
          // With every entity in view, the user chooses; a request cannot move entity afterwards.
          entityId={entityId ?? (entities.length === 1 ? entities[0]!.id : "")}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
          returnFocusTo={requestAction}
          onClose={() => {
            focusAfterClose.current = true;
            setCreating(false);
          }}
          onOpenRequest={(id, organisation) => {
            setCreating(false);
            show(id, organisation);
          }}
          onSaved={(saved, note) => {
            setCreating(false);
            setCreated({ id: saved.summary.id, reference: saved.summary.reference, note });
            if (onRecordChange) onRecordChange(saved.summary.id, saved.summary.entityId);
            else setOpen(saved.summary.id);
          }}
        />
      ) : null}
    </section>
  );
}
