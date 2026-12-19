import { Button } from "../ui/Action";
import { useCallback, useEffect, useRef, useState } from "react";
import type { DashboardApi } from "../api/dashboard";
import { ApiError, isAccessFailure } from "../api/client";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import type { RequestBooking } from "../servicerequests/navigation";
import { ScheduleCombobox } from "./ScheduleCombobox";

/**
 * Finds an open service request of the entity to book a visit against (SR-FR-12). The request holds the
 * customer, contact details and site, so a chosen request fills them in. Read-only; responses cannot
 * cross an entity change.
 */
export function ScheduleRequestPicker({
  api,
  entityId,
  selected,
  onChoose,
  onUnlink,
  onAccessDenied,
  onResolving,
}: {
  api: DashboardApi;
  entityId: string;
  selected: { id: string; reference: string } | null;
  onChoose(value: RequestBooking): void;
  onUnlink(): void;
  onAccessDenied(): void;
  onResolving(value: boolean): void;
}) {
  const [query, setQuery] = useState("");
  const [term, setTerm] = useState("");
  const [resolving, setResolving] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => {
    const timer = setTimeout(() => setTerm(query.trim()), 300);
    return () => clearTimeout(timer);
  }, [query]);
  useEffect(
    () => () => {
      pending.current?.abort();
      onResolving(false);
    },
    [entityId, onResolving],
  );
  const requests = api.serviceRequests;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        // Only open requests: a closed one has to be reopened before a visit can be booked.
        const page = await requests!.list(
          {
            entityId,
            filter: "OPEN",
            status: "",
            search: term,
            page: 1,
            sort: "CUSTOMER",
            direction: "ASC",
          },
          signal,
        );
        return page.items;
      } catch (e) {
        if (!signal.aborted && isAccessFailure(e)) onAccessDenied();
        throw e;
      }
    },
    [requests, entityId, term, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["schedule-request", entityId, term]),
    load,
    !!requests && term.length >= 2,
  );
  async function choose(id: string) {
    if (!requests) return;
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setResolving(true);
    onResolving(true);
    setError(null);
    try {
      const detail = await requests.get(id, controller.signal);
      if (controller.signal.aborted) return;
      if (detail.summary.entityId !== entityId) throw new ApiError(502, "INVALID_RESPONSE");
      const { summary } = detail;
      onChoose({
        requestId: summary.id,
        reference: summary.reference,
        entityId,
        customerName: summary.customerName,
        contactDetails: detail.contactDetails,
        siteAddress: summary.siteAddress,
        description: summary.issueDescription,
        contact: detail.contact
          ? { id: detail.contact.id, name: detail.contact.name ?? summary.customerName }
          : null,
      });
      setQuery("");
      setTerm("");
    } catch (e) {
      if (!controller.signal.aborted) {
        setError(e);
        if (isAccessFailure(e)) onAccessDenied();
      }
    } finally {
      if (!controller.signal.aborted) {
        setResolving(false);
        onResolving(false);
      }
    }
  }
  const matches = term.length >= 2 ? (resource.data ?? []) : [];
  if (!requests) return null;
  return (
    <section className="schedule-contact" aria-label="Linked service request">
      {selected ? (
        <p className="schedule-chip">
          <span>
            Linked service request: <strong>{selected.reference}</strong>
          </span>
          <Button variant="text" disabled={resolving} onClick={onUnlink}>
            Remove request link
          </Button>
        </p>
      ) : null}
      {selected ? null : (
        <ScheduleCombobox
          label="Search service requests"
          placeholder="Reference, customer or site"
          disabled={resolving}
          value={query}
          onValueChange={setQuery}
          options={matches.map((request) => ({
            id: request.id,
            title: `${request.reference} · ${request.customerName}`,
            detail: [request.siteAddress, request.issueDescription].filter(Boolean).join(" · "),
          }))}
          onSelect={(id) => void choose(id)}
          status={
            query.trim().length === 1
              ? "Type at least 2 characters."
              : term.length >= 2 && resource.status === "loading"
                ? "Searching service requests…"
                : term.length >= 2 && resource.status === "success" && !matches.length
                  ? "No open service requests match. Link a contact instead."
                  : undefined
          }
        />
      )}
      {resolving ? <p role="status">Reading the service request…</p> : null}
      {error ? (
        <Failure error={error} onRetry={() => setError(null)} label="Dismiss request error" />
      ) : null}
      {term.length >= 2 && resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry request search" />
      ) : null}
    </section>
  );
}
