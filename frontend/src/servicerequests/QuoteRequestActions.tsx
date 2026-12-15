import { useCallback, useEffect, useState } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import { ServiceRequestForm } from "./ServiceRequestForm";

export function QuoteRequestActions({
  api,
  entity,
  profile,
  quoteId,
  customerName,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  quoteId: string;
  customerName: string;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  const [dialog, setDialog] = useState<"link" | "create" | null>(null);
  const [search, setSearch] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");
  const [page, setPage] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => {
    const timer = setTimeout(() => setDebouncedSearch(search), 300);
    return () => clearTimeout(timer);
  }, [search]);
  const loadLink = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.recordLink(entity.id, "QUOTE", quoteId, signal);
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entity.id, quoteId, onAccessDenied],
  );
  const link = useResource(
    JSON.stringify(["quote-request", profile.subject, entity.id, quoteId]),
    loadLink,
    !!api.serviceRequests,
  );
  const loadRequests = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.list(
          {
            entityId: entity.id,
            filter: "OPEN",
            status: "",
            search: debouncedSearch,
            page,
            sort: "REFERENCE",
            direction: "ASC",
          },
          signal,
        );
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entity.id, debouncedSearch, page, onAccessDenied],
  );
  const requests = useResource(
    JSON.stringify(["quote-request-choices", profile.subject, entity.id, debouncedSearch, page]),
    loadRequests,
    dialog === "link",
  );

  async function connect(requestId: string, version: number) {
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.link(requestId, version, "QUOTE", quoteId);
      setDialog(null);
      link.refresh();
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  if (!api.serviceRequests) return null;
  if (link.error)
    return (
      <Failure error={link.error} onRetry={link.refresh} label="Retry service request lookup" />
    );
  if (!link.data || link.data.requestId || !link.data.canLink) return null;
  return (
    <>
      <section className="card request-section" aria-label="Service request for quote">
        <h2>Service request</h2>
        <p>No service request is linked to this quote.</p>
        <button
          type="button"
          onClick={() => {
            setError("");
            setDialog("link");
          }}
        >
          Link existing request
        </button>{" "}
        {profile.role === "DIRECTOR" || profile.role === "FINANCIAL_ADMIN" ? (
          <button type="button" onClick={() => setDialog("create")}>
            Create service request
          </button>
        ) : null}
      </section>
      {dialog === "link" ? (
        <Modal title="Link a service request" onClose={() => !busy && setDialog(null)}>
          <p>Choose an open request in {entity.displayName}. The quote will remain in Xero.</p>
          <label htmlFor="quote-request-search">Search requests</label>
          <input
            id="quote-request-search"
            type="search"
            value={search}
            onChange={(event) => {
              setSearch(event.target.value);
              setPage(1);
            }}
          />
          {error ? <p role="alert">{error}</p> : null}
          {requests.status === "loading" ? <Loading label="Loading requests" /> : null}
          {requests.error ? (
            <Failure error={requests.error} onRetry={requests.refresh} label="Retry requests" />
          ) : null}
          {requests.data ? (
            <>
              {requests.data.items.length ? (
                <ul>
                  {requests.data.items.map((request) => (
                    <li key={request.id}>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void connect(request.id, request.version)}
                      >
                        {request.reference} · {request.customerName} · {request.siteAddress}
                      </button>
                    </li>
                  ))}
                </ul>
              ) : (
                <p>No open requests match.</p>
              )}
              <button type="button" disabled={page <= 1 || busy} onClick={() => setPage(page - 1)}>
                Previous
              </button>{" "}
              <span>Page {page}</span>{" "}
              <button
                type="button"
                disabled={!requests.data.more || busy}
                onClick={() => setPage(page + 1)}
              >
                Next
              </button>
            </>
          ) : null}
        </Modal>
      ) : null}
      {dialog === "create" ? (
        <ServiceRequestForm
          api={api}
          entities={[entity]}
          entityId={entity.id}
          quoteSource={{ id: quoteId, customerName }}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
          onClose={() => setDialog(null)}
          onSaved={() => {
            setDialog(null);
            link.refresh();
          }}
        />
      ) : null}
    </>
  );
}
