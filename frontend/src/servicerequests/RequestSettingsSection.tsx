import { Button } from "../ui/Action";
import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { Entity } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure, Loading, Notice } from "../ui/Feedback";
import type { RequestSettings } from "./contracts";
import "./serviceRequests.css";

const shortCodePattern = /^!?[A-Za-z0-9_-]{1,32}$/;

/** Per-entity request settings (SR-FR-24, 28). Director only; the server enforces it. */
export function RequestSettingsSection({
  api,
  entities,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  entities: Entity[];
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}) {
  const dirty = useRef(new Set<string>());
  const changed = useCallback(
    (entity: string, value: boolean) => {
      if (value) dirty.current.add(entity);
      else dirty.current.delete(entity);
      onDirty(dirty.current.size > 0);
    },
    [onDirty],
  );
  return (
    <>
      <h2>Service requests</h2>
      <p>When a request counts as overdue, and how to link to its customer in Xero.</p>
      {entities.map((entity) => (
        <EntityRequestSettings
          key={entity.id}
          api={api}
          entity={entity}
          onDirty={changed}
          onAccessDenied={onAccessDenied}
        />
      ))}
      {!entities.length ? <Notice>No entities are available.</Notice> : null}
    </>
  );
}

function EntityRequestSettings({
  api,
  entity,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  entity: Entity;
  onDirty(entity: string, value: boolean): void;
  onAccessDenied(): void;
}) {
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.serviceRequests!.settings(entity.id, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, onAccessDenied],
  );
  const resource = useResource(`request-settings:${entity.id}`, load);
  return (
    <section className="card request-section" aria-label={entity.displayName}>
      <h3>{entity.displayName}</h3>
      {resource.status === "loading" ? <Loading label="Loading settings…" /> : null}
      {resource.error ? <Failure error={resource.error} onRetry={resource.refresh} /> : null}
      {resource.data ? (
        <SettingsForm
          api={api}
          entity={entity}
          initial={resource.data}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
    </section>
  );
}

function SettingsForm({
  api,
  entity,
  initial,
  onDirty,
  onAccessDenied,
}: {
  api: DashboardApi;
  entity: Entity;
  initial: RequestSettings;
  onDirty(entity: string, value: boolean): void;
  onAccessDenied(): void;
}) {
  const ids = useId();
  const [days, setDays] = useState(String(initial.overdueWorkingDays));
  const [shortCode, setShortCode] = useState(initial.xeroShortCode ?? "");
  const [expiry, setExpiry] = useState(String(initial.quoteExpiryDays));
  const [submitted, setSubmitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  useEffect(() => () => onDirty(entity.id, false), [entity.id, onDirty]);
  const number = Number(days);
  const daysProblem =
    Number.isInteger(number) && number >= 1 && number <= 60
      ? null
      : "Enter a whole number from 1 to 60.";
  const expiryNumber = Number(expiry);
  const expiryProblem =
    Number.isInteger(expiryNumber) && expiryNumber >= 1 && expiryNumber <= 365
      ? null
      : "Enter a whole number from 1 to 365.";
  const codeProblem =
    !shortCode.trim() || shortCodePattern.test(shortCode.trim())
      ? null
      : "Use letters, numbers, - or _, with an optional ! at the start.";

  function edit(update: () => void) {
    update();
    setMessage("");
    setError("");
    onDirty(entity.id, true);
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    setSubmitted(true);
    if (daysProblem || codeProblem || expiryProblem) return;
    setBusy(true);
    setError("");
    try {
      await api.serviceRequests!.saveSettings({
        entityId: entity.id,
        overdueWorkingDays: number,
        xeroShortCode: shortCode.trim() || null,
        quoteExpiryDays: expiryNumber,
      });
      onDirty(entity.id, false);
      setMessage("Saved.");
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form noValidate onSubmit={(event) => void save(event)}>
      <div className="request-field">
        <label htmlFor={`${ids}-days`}>Overdue after (working days)</label>
        <input
          id={`${ids}-days`}
          type="number"
          min={1}
          max={60}
          value={days}
          aria-invalid={(submitted && !!daysProblem) || undefined}
          aria-describedby={submitted && daysProblem ? `${ids}-days-error` : undefined}
          onChange={(event) => edit(() => setDays(event.target.value))}
        />
        {submitted && daysProblem ? (
          <p id={`${ids}-days-error`} className="request-field-error">
            {daysProblem}
          </p>
        ) : null}
      </div>
      <div className="request-field">
        <label htmlFor={`${ids}-expiry`}>Quote expires after (days)</label>
        <input
          id={`${ids}-expiry`}
          type="number"
          min={1}
          max={365}
          value={expiry}
          aria-invalid={(submitted && !!expiryProblem) || undefined}
          aria-describedby={submitted && expiryProblem ? `${ids}-expiry-error` : undefined}
          onChange={(event) => edit(() => setExpiry(event.target.value))}
        />
        {submitted && expiryProblem ? (
          <p id={`${ids}-expiry-error`} className="request-field-error">
            {expiryProblem}
          </p>
        ) : null}
      </div>
      <div className="request-field">
        <label htmlFor={`${ids}-code`}>Xero organisation short code (optional)</label>
        <input
          id={`${ids}-code`}
          value={shortCode}
          maxLength={33}
          aria-invalid={(submitted && !!codeProblem) || undefined}
          aria-describedby={`${ids}-code-help`}
          onChange={(event) => edit(() => setShortCode(event.target.value))}
        />
        <p id={`${ids}-code-help`} className="supporting">
          Used for the “Open in Xero” customer link. Leave blank to hide the link.
        </p>
        {submitted && codeProblem ? <p className="request-field-error">{codeProblem}</p> : null}
      </div>
      {error ? (
        <p role="alert" className="request-field-error">
          {error}
        </p>
      ) : null}
      {message ? <p role="status">{message}</p> : null}
      <Button variant="primary" type="submit" busy={busy}>
        Save {entity.displayName}
      </Button>
    </form>
  );
}
