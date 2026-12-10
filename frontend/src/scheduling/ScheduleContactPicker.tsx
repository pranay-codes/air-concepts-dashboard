import { useCallback, useEffect, useRef, useState } from "react";
import type { DashboardApi } from "../api/dashboard";
import { isAccessFailure, ApiError } from "../api/client";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import type { ScheduleContactDetails } from "./contracts";

/** Explicit read-only Xero lookup; resolve responses cannot cross an entity change. */
export function ScheduleContactPicker({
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
  selected: { id: string; name: string } | null;
  onChoose(value: ScheduleContactDetails): void;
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
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.searchScheduleContacts(entityId, term, signal);
      } catch (e) {
        if (!signal.aborted && isAccessFailure(e)) onAccessDenied();
        throw e;
      }
    },
    [api, entityId, term, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["schedule-contact", entityId, term]),
    load,
    term.length >= 2,
  );
  async function choose(id: string) {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setResolving(true);
    onResolving(true);
    setError(null);
    try {
      const profile = await api.resolveScheduleContact(entityId, id, controller.signal);
      if (controller.signal.aborted) return;
      if (profile.entityId !== entityId) throw new ApiError(502, "INVALID_RESPONSE");
      onChoose(profile);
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
  return (
    <section className="schedule-search" aria-label="Linked Xero contact">
      <h3>Xero contact (optional)</h3>
      {selected ? (
        <p>
          Linked contact: <strong>{selected.name}</strong>{" "}
          <button type="button" disabled={resolving} onClick={onUnlink}>
            Remove contact link
          </button>
        </p>
      ) : null}
      <label>
        Search Xero contacts
        <input
          value={query}
          maxLength={100}
          onKeyDown={(event) => {
            if (event.key === "Enter") event.preventDefault();
          }}
          disabled={resolving}
          onChange={(e) => {
            e.stopPropagation();
            setQuery(e.target.value);
          }}
        />
      </label>
      <p className="supporting">
        Search at least 2 characters. Selecting a contact fills its available details and physical
        address. Check the site address before saving. Up to 20 matches are shown; narrow your
        search for more specific results.
      </p>
      {resolving ? <p role="status">Reading contact details from Xero…</p> : null}
      {error ? (
        <Failure error={error} onRetry={() => setError(null)} label="Dismiss contact error" />
      ) : null}
      {term.length >= 2 && resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry contact search" />
      ) : null}
      {term.length >= 2 && resource.status === "loading" ? (
        <p role="status">Searching Xero contacts…</p>
      ) : null}
      {term.length >= 2 && resource.data ? (
        <>
          <ul>
            {resource.data.map((contact) => (
              <li key={contact.id}>
                <button type="button" disabled={resolving} onClick={() => void choose(contact.id)}>
                  {contact.name}
                </button>
              </li>
            ))}
          </ul>
          {!resource.data.length ? (
            <p>No matching Xero contacts. You can enter the details manually.</p>
          ) : null}
        </>
      ) : null}
    </section>
  );
}
