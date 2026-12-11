import { useCallback, useEffect, useId, useState } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { PageHeader } from "../ui/PageHeader";
import { useMediaQuery } from "../ui/useMediaQuery";
import type { RequestFilter, RequestStatus, RequestSummary } from "./contracts";
import { ServiceRequestDetail, type RequestRecordHandlers } from "./ServiceRequestDetail";
import { ServiceRequestForm } from "./ServiceRequestForm";
import { actionLabels, daysText, flagLabels, statusLabels, who } from "./text";
import "./serviceRequests.css";

type CountKey = "open" | "needsMe" | "unassigned" | "overdue";
const tiles: { key: RequestFilter; label: string; count?: CountKey }[] = [
  { key: "OPEN", label: "Open", count: "open" },
  { key: "NEEDS_ME", label: "Needs me", count: "needsMe" },
  { key: "UNASSIGNED", label: "Unassigned", count: "unassigned" },
  { key: "OVERDUE", label: "Overdue", count: "overdue" },
  { key: "CLOSED", label: "Closed" },
  { key: "ALL", label: "All" },
];

function flags(request: RequestSummary) {
  return request.flags.map((flag) => (
    <span key={flag} className={`badge ${flag === "OVERDUE" ? "error" : "warning"}`}>
      {flagLabels[flag]}
    </span>
  ));
}

export function ServiceRequests({
  api,
  profile,
  entity,
  entities,
  target,
  onTargetShown,
  onDirty,
  onAccessDenied,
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
  onDirty(value: boolean): void;
  onAccessDenied(): void;
} & RequestRecordHandlers) {
  const ids = useId();
  const [open, setOpen] = useState<string | null>(target ?? null);
  const [creating, setCreating] = useState(false);
  const [filter, setFilter] = useState<RequestFilter>("OPEN");
  const [status, setStatus] = useState<RequestStatus | "">("");
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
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
        return await api.serviceRequests!.list({ entityId, filter, status, search, page }, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, filter, status, search, page, onAccessDenied],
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
    ]),
    load,
    !open,
  );
  useRefreshOnSync(resource.revalidate, entityId);
  const compact = useMediaQuery("(width < 48rem)");
  const canCreate = profile.role !== "STANDARD_USER" && entities.length > 0;

  if (open)
    return (
      <ServiceRequestDetail
        key={open}
        api={api}
        profile={profile}
        entities={entities}
        requestId={open}
        onBack={() => setOpen(null)}
        onOpenRequest={setOpen}
        onDirty={onDirty}
        onAccessDenied={onAccessDenied}
        {...records}
      />
    );

  const data = resource.data;
  const filtered = filter !== "OPEN" || status !== "" || search !== "";
  const openButton = (request: RequestSummary) => (
    <button
      type="button"
      className="row-title"
      aria-label={`Open ${request.reference}`}
      onClick={() => setOpen(request.id)}
    >
      {request.reference}
    </button>
  );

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
          canCreate ? (
            <button type="button" className="primary" onClick={() => setCreating(true)}>
              New request
            </button>
          ) : null
        }
      />
      <div className="mywork-summary" role="group" aria-label="Filter requests">
        {tiles.map((tile) => (
          <button
            key={tile.key}
            type="button"
            className="mywork-tile"
            aria-pressed={filter === tile.key}
            onClick={() => {
              setFilter(tile.key);
              setPage(1);
            }}
          >
            <span>{tile.label}</span>{" "}
            {tile.count && data ? <strong>{data.counts[tile.count]}</strong> : null}
          </button>
        ))}
      </div>
      <div className="work-toolbar">
        <div className="work-field">
          <label htmlFor={`${ids}-search`}>Search requests</label>
          <input
            id={`${ids}-search`}
            type="search"
            maxLength={100}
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
      </div>
      {resource.status === "loading" ? <Loading label="Loading requests…" /> : null}
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry requests" />
      ) : null}
      {data && !data.items.length ? (
        <Notice>{filtered ? "No requests match these filters." : "No open requests."}</Notice>
      ) : null}
      {data?.items.length ? (
        compact ? (
          <ul className="mywork-cards" aria-label="Service requests">
            {data.items.map((request) => (
              <li key={request.id}>
                <article className="card mywork-card">
                  <div className="mywork-card-head">
                    <h2 className="request-card-title">{openButton(request)}</h2>
                    <span className="badge information">{statusLabels[request.status]}</span>
                  </div>
                  <p>{request.customerName}</p>
                  <p className="supporting">
                    {request.siteAddress} · {request.entityName}
                  </p>
                  <p className="status-group">{flags(request)}</p>
                  <dl className="mywork-facts">
                    <div>
                      <dt>Next action</dt>
                      <dd>{actionLabels[request.nextAction]}</dd>
                    </div>
                    <div>
                      <dt>With</dt>
                      <dd>{who(request)}</dd>
                    </div>
                    <div>
                      <dt>Time in status</dt>
                      <dd>{daysText(request.daysInStatus)}</dd>
                    </div>
                  </dl>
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
            <table className="data-grid">
              <caption>Service requests · {entity?.displayName ?? "All entities"}</caption>
              <thead>
                <tr>
                  <th scope="col">Request</th>
                  <th scope="col">Customer</th>
                  <th scope="col">Status</th>
                  <th scope="col">Next action</th>
                  <th scope="col">With</th>
                </tr>
              </thead>
              <tbody>
                {data.items.map((request) => (
                  <tr key={request.id}>
                    <th scope="row">
                      {openButton(request)}
                      <span className="supporting">{request.entityName}</span>
                    </th>
                    <td className="wrap">
                      {request.customerName}
                      <span className="supporting request-block">{request.siteAddress}</span>
                    </td>
                    <td>
                      <span className="badge information">{statusLabels[request.status]}</span>
                      <span className="supporting request-block">
                        {daysText(request.daysInStatus)}
                      </span>
                    </td>
                    <td className="wrap">
                      {actionLabels[request.nextAction]}
                      <span className="status-group">{flags(request)}</span>
                    </td>
                    <td>{who(request)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )
      ) : null}
      {data && (page > 1 || data.more) ? (
        <div className="pagination">
          <button type="button" disabled={page === 1} onClick={() => setPage((p) => p - 1)}>
            Previous
          </button>
          <span>Page {page}</span>
          <button type="button" disabled={!data.more} onClick={() => setPage((p) => p + 1)}>
            Next
          </button>
        </div>
      ) : null}
      {creating ? (
        <ServiceRequestForm
          api={api}
          entities={entities}
          entityId={entityId ?? entities[0]?.id ?? ""}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
          onClose={() => setCreating(false)}
          onSaved={(saved) => {
            setCreating(false);
            setOpen(saved.summary.id);
          }}
        />
      ) : null}
    </section>
  );
}
