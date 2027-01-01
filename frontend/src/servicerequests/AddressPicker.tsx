import { useCallback, useEffect, useRef, useState } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { ScheduleCombobox } from "../scheduling/ScheduleCombobox";
import { Link } from "../ui/Action";

/** A street number and the start of a street name; anything less matches too much to help. */
const searchable = (text: string) => /\d\S*[\s,]+.*\p{L}/u.test(text) && text.length <= 200;

/**
 * SR-ADDR-01: an address field with suggestions from the LINZ register. The typed text is always kept, so an address
 * that is not listed yet, or an outage, never stops the request.
 */
export function AddressPicker({
  api,
  label,
  value,
  error,
  readOnly = false,
  credit = false,
  onChange,
  onAccessDenied,
}: {
  api: DashboardApi;
  label: string;
  value: string;
  error?: string | undefined;
  readOnly?: boolean;
  /** Shows the attribution the LINZ licence requires; once per form is enough. */
  credit?: boolean;
  onChange(value: string): void;
  onAccessDenied(): void;
}) {
  /** What the user typed here. Empty after a choice, and for text that came from elsewhere. */
  const [typed, setTyped] = useState("");
  const [term, setTerm] = useState("");
  // Keep recent results only for this mounted field, never across sessions or users.
  const cache = useRef(new Map<string, { expires: number; addresses: string[] }>());
  const cacheApi = useRef(api);
  const wanted = readOnly ? "" : typed.trim();
  useEffect(() => {
    const timer = setTimeout(() => setTerm(wanted), 300);
    return () => clearTimeout(timer);
  }, [wanted]);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        if (cacheApi.current !== api) {
          cache.current.clear();
          cacheApi.current = api;
        }
        const key = term.trim().replace(/\s+/g, " ").toLowerCase();
        const found = cache.current.get(key);
        if (found && found.expires > Date.now()) return found.addresses;
        cache.current.delete(key);
        const addresses = await api.serviceRequests!.addresses(term, signal);
        if (!signal.aborted) {
          if (cache.current.size >= 50) cache.current.delete(cache.current.keys().next().value!);
          cache.current.set(key, { expires: Date.now() + 60_000, addresses });
        }
        return addresses;
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) {
          cache.current.clear();
          onAccessDenied();
        }
        throw failure;
      }
    },
    [api, term, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["request-addresses", term]),
    load,
    searchable(term) && term === wanted,
  );
  // Suggestions for earlier text are never offered against what is typed now.
  const matches = term === wanted ? (resource.data ?? []) : [];
  const status = !searchable(wanted)
    ? undefined
    : term !== wanted || resource.status === "loading"
      ? "Searching addresses…"
      : resource.error
        ? "Address suggestions are unavailable. You can still type the address."
        : matches.length
          ? undefined
          : "No matching address found. Check it, or keep what you typed.";
  return (
    <div className="request-field">
      <ScheduleCombobox
        label={label}
        placeholder="Start with the street number"
        maxLength={2000}
        // Older addresses can have line breaks, which a single-line field would drop without a separator.
        value={value.replace(/\s*\n\s*/g, ", ")}
        error={error}
        readOnly={readOnly}
        options={matches.map((address) => ({ id: address, title: address }))}
        status={status}
        onValueChange={(text) => {
          setTyped(text);
          onChange(text);
        }}
        onSelect={(address) => {
          setTyped("");
          setTerm("");
          onChange(address);
        }}
      >
        {credit ? (
          <p className="supporting address-source">
            Address suggestions from{" "}
            <Link
              href="https://data.linz.govt.nz/layer/123113-nz-addresses/"
              target="_blank"
              rel="noreferrer"
            >
              LINZ<span className="visually-hidden"> (new tab)</span>
            </Link>
            , CC BY 4.0
          </p>
        ) : null}
      </ScheduleCombobox>
    </div>
  );
}
