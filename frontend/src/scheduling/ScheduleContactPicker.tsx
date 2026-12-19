import { Button } from "../ui/Action";
import { useCallback, useEffect, useRef, useState } from "react";
import type { DashboardApi } from "../api/dashboard";
import { isAccessFailure, ApiError } from "../api/client";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import type { ScheduleContactDetails } from "./contracts";
import { ScheduleCombobox } from "./ScheduleCombobox";

/** Explicit read-only Xero lookup; resolve responses cannot cross an entity change. */
export function ScheduleContactPicker({
  api,
  entityId,
  selected,
  onChoose,
  onUnlink,
  onAccessDenied,
  onResolving,
  label = "Search Xero contacts (optional)",
}: {
  api: DashboardApi;
  entityId: string;
  /** Drop "(optional)" where a contact is the only way to link a new appointment. */
  label?: string;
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
  const matches = term.length >= 2 ? (resource.data ?? []) : [];
  return (
    <section className="schedule-contact" aria-label="Linked Xero contact">
      {selected ? (
        <p className="schedule-chip">
          <span>
            Linked contact: <strong>{selected.name}</strong>
          </span>
          <Button variant="text" disabled={resolving} onClick={onUnlink}>
            Remove contact link
          </Button>
        </p>
      ) : null}
      <ScheduleCombobox
        label={label}
        placeholder="Type to fill contact details and address"
        disabled={resolving}
        value={query}
        onValueChange={setQuery}
        options={matches.map((contact) => ({ id: contact.id, title: contact.name }))}
        onSelect={(id) => void choose(id)}
        status={
          query.trim().length === 1
            ? "Type at least 2 characters."
            : term.length >= 2 && resource.status === "loading"
              ? "Searching Xero contacts…"
              : term.length >= 2 && resource.status === "success" && !matches.length
                ? "No matching Xero contacts. You can enter the details manually."
                : matches.length >= 20
                  ? "Showing 20 matches. Type more to narrow them."
                  : undefined
        }
      />
      {resolving ? <p role="status">Reading contact details from Xero…</p> : null}
      {error ? (
        <Failure error={error} onRetry={() => setError(null)} label="Dismiss contact error" />
      ) : null}
      {term.length >= 2 && resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry contact search" />
      ) : null}
    </section>
  );
}
