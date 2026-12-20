import { useEffect, useReducer, useRef, useState } from "react";
import { apiMessage, isAccessFailure, ApiError } from "../api/client";
import { toast } from "../ui/toast/toastStore";
import type { Entity, Profile, WorkflowSyncStatus } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { stepLabels, syncErrorMessage } from "./syncMessages";
import type { SyncRevisions } from "./syncRevision";

export const POLL_MS = 2000;
const MAX_POLL_FAILURES = 5;
/** The server allows one sync per entity a minute; it sends no wait time for this, so the default is used. */
export const COOLDOWN_MS = 60_000;
const lostMessage = "The sync result is unknown. Run Sync Workflows again.";
const unreachableMessage = "Sync status is unavailable. Check again later before syncing.";

/** "load" is a look at the current state; "start" and "poll" follow a run this page is waiting for. */
type Source = "load" | "start" | "poll";

interface State {
  statuses: Record<string, WorkflowSyncStatus>;
  unavailable: Record<string, boolean>;
  /** entity ID to the run being waited for */
  watched: Record<string, string>;
  revisions: SyncRevisions;
  /** the entities the next report covers */
  batch: string[];
  problems: Record<string, string>;
}
type Action =
  | { type: "status"; source: Source; status: WorkflowSyncStatus }
  | { type: "unavailable"; entityId: string }
  | { type: "failed"; entityId: string; message: string }
  | { type: "clear" };

const empty: State = {
  statuses: {},
  unavailable: {},
  watched: {},
  revisions: {},
  batch: [],
  problems: {},
};

function without<T>(record: Record<string, T>, key: string): Record<string, T> {
  const next = { ...record };
  delete next[key];
  return next;
}
const include = (list: string[], id: string) => (list.includes(id) ? list : [...list, id]);
const finished = (revisions: SyncRevisions, id: string) => ({
  ...revisions,
  [id]: (revisions[id] ?? 0) + 1,
});

function reduce(state: State, action: Action): State {
  if (action.type === "clear") return { ...state, batch: [], problems: {} };
  if (action.type === "unavailable")
    return { ...state, unavailable: { ...state.unavailable, [action.entityId]: true } };
  if (action.type === "failed") {
    const { entityId } = action;
    const wasWatched = entityId in state.watched;
    return {
      ...state,
      watched: without(state.watched, entityId),
      revisions: wasWatched ? finished(state.revisions, entityId) : state.revisions,
      batch: include(state.batch, entityId),
      problems: { ...state.problems, [entityId]: action.message },
    };
  }
  const { status, source } = action;
  const id = status.entityId;
  const waiting = state.watched[id];
  // A look at the state may have been sent before this page's run began, so it cannot end the wait.
  if (source === "load" && waiting && status.runId !== waiting) return state;
  const next = {
    ...state,
    statuses: { ...state.statuses, [id]: status },
    unavailable: without(state.unavailable, id),
  };
  const running = status.state === "RUNNING" && Boolean(status.runId);
  if (running) {
    const fresh = Object.keys(state.watched).length === 0 && !state.batch.includes(id);
    // A run seen on load starts its own report; clicks have already cleared the last one.
    const replace = source === "load" && fresh;
    return {
      ...next,
      watched: { ...state.watched, [id]: status.runId! },
      batch: replace ? [id] : include(state.batch, id),
      problems: replace ? {} : without(state.problems, id),
    };
  }
  if (!waiting && source !== "start") return next;
  return {
    ...next,
    watched: without(state.watched, id),
    revisions: finished(state.revisions, id),
    batch: include(state.batch, id),
    problems: status.state === "IDLE" ? { ...state.problems, [id]: lostMessage } : state.problems,
  };
}

export interface SyncReport {
  tone: "success" | "warning" | "error";
  title: string;
  lines: string[];
}

/** One line per distinct problem, naming the steps it stopped. */
function stepLines(status: WorkflowSyncStatus): string[] {
  const byCode = new Map<string, string[]>();
  for (const step of status.steps) {
    if (step.state !== "FAILED") continue;
    const code = step.code ?? "";
    byCode.set(code, [...(byCode.get(code) ?? []), stepLabels[step.step]]);
  }
  return [...byCode].map(([code, steps]) => `${steps.join(", ")}: ${syncErrorMessage(code)}`);
}

function report(state: State, entities: Entity[], inView: Entity[]): SyncReport | null {
  if (!state.batch.length || state.batch.some((id) => id in state.watched)) return null;
  const named = state.batch.length > 1 || !inView.some((entity) => entity.id === state.batch[0]);
  const lines: string[] = [];
  let complete = 0;
  let failed = 0;
  for (const id of state.batch) {
    const prefix = named
      ? `${entities.find((entity) => entity.id === id)?.displayName ?? "Entity"}: `
      : "";
    const problem = state.problems[id];
    const status = state.statuses[id];
    if (problem || !status) {
      failed += 1;
      lines.push(prefix + (problem ?? lostMessage));
      continue;
    }
    if (status.state === "SUCCEEDED") complete += 1;
    if (status.state === "FAILED") failed += 1;
    lines.push(...stepLines(status).map((line) => prefix + line));
  }
  if (complete === state.batch.length)
    return { tone: "success", title: "Sync complete. The latest data is shown.", lines };
  if (failed === state.batch.length) return { tone: "error", title: "Sync failed.", lines };
  return { tone: "warning", title: "Sync partly completed.", lines };
}

/**
 * GL-SYNC-10: starts and follows the server's sync for the entities in view. State is keyed by entity ID, and it lives in
 * the workspace so a sync carries on while the user moves between pages.
 */
export function useWorkflowSync({
  api,
  profile,
  entities,
  inView,
  onAccessDenied,
}: {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  inView: Entity[];
  onAccessDenied(): void;
}) {
  const [state, dispatch] = useReducer(reduce, empty);
  const [starting, setStarting] = useState(false);
  /** entity ID to the time its sync cooldown ends */
  const [cooldowns, setCooldowns] = useState<Record<string, number>>({});
  const [now, setNow] = useState(Date.now);
  const inFlight = useRef(false);
  const viewKey = inView.map((entity) => entity.id).join(",");
  const watchKey = Object.keys(state.watched).sort().join(",");

  useEffect(() => {
    if (!viewKey) return;
    const controller = new AbortController();
    const load = () => {
      for (const id of viewKey.split(","))
        api
          .workflowSync(id, controller.signal)
          .then((status) => {
            if (!controller.signal.aborted) dispatch({ type: "status", source: "load", status });
          })
          .catch(() => {
            // The control still works without a status; the last sync time is shown as unavailable.
            if (!controller.signal.aborted) dispatch({ type: "unavailable", entityId: id });
          });
    };
    load();
    window.addEventListener("focus", load);
    return () => {
      window.removeEventListener("focus", load);
      controller.abort();
    };
  }, [api, viewKey]);

  useEffect(() => {
    if (!watchKey) return;
    const controller = new AbortController();
    const failures = new Map<string, number>();
    let timer: ReturnType<typeof setTimeout>;
    const poll = async () => {
      await Promise.all(
        watchKey.split(",").map(async (id) => {
          try {
            const status = await api.workflowSync(id, controller.signal);
            failures.delete(id);
            if (!controller.signal.aborted) dispatch({ type: "status", source: "poll", status });
          } catch (error) {
            if (controller.signal.aborted) return;
            const count = (failures.get(id) ?? 0) + 1;
            failures.set(id, count);
            const denied = isAccessFailure(error);
            if (!denied && count < MAX_POLL_FAILURES) return;
            dispatch({ type: "failed", entityId: id, message: unreachableMessage });
            if (denied) onAccessDenied();
          }
        }),
      );
      if (!controller.signal.aborted) timer = setTimeout(() => void poll(), POLL_MS);
    };
    timer = setTimeout(() => void poll(), POLL_MS);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [api, watchKey, onAccessDenied]);

  const permitted = inView.filter((entity) => state.statuses[entity.id]?.canSync !== false);
  const cooling = Object.values(cooldowns).some((until) => until > now);
  useEffect(() => {
    if (!cooling) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [cooling]);
  const available = permitted.filter((entity) => (cooldowns[entity.id] ?? 0) <= now);
  // The button waits only when every entity it would sync is cooling down.
  const cooldownSeconds =
    permitted.length && !available.length
      ? Math.ceil(Math.max(...permitted.map((entity) => cooldowns[entity.id]! - now)) / 1000)
      : 0;
  const running = inView.some((entity) => entity.id in state.watched);
  const busy = starting || running;
  const visible =
    inView.length > 0 &&
    (profile.role !== "STANDARD_USER" ||
      inView.some((entity) => state.statuses[entity.id]?.canSync));

  async function start() {
    if (inFlight.current || running || !available.length) return;
    inFlight.current = true;
    setStarting(true);
    dispatch({ type: "clear" });
    const throttled: string[] = [];
    await Promise.all(
      available.map(async (entity) => {
        try {
          const status = await api.startWorkflowSync(entity.id);
          dispatch({ type: "status", source: "start", status });
        } catch (error) {
          // In "All entities", an entity this user may not sync is left out rather than reported.
          const forbidden = error instanceof ApiError && error.status === 403;
          if (forbidden && permitted.length > 1) return;
          // Syncing too soon is a wait, not a failure.
          if (error instanceof ApiError && error.code === "SYNC_RATE_LIMITED") {
            const until = error.retryAt ?? Date.now() + COOLDOWN_MS;
            setCooldowns((current) => ({ ...current, [entity.id]: until }));
            setNow(Date.now());
            throttled.push(entity.id);
            return;
          }
          dispatch({ type: "failed", entityId: entity.id, message: apiMessage(error) });
          if (isAccessFailure(error)) onAccessDenied();
        }
      }),
    );
    if (throttled.length)
      toast.warning({
        key: "sync-cooldown",
        title: "Sync was run a moment ago.",
        detail: ["Try again in about a minute."],
      });
    inFlight.current = false;
    setStarting(false);
  }

  // The oldest of the entities in view: everything shown is at least this fresh.
  const successes = permitted.map((entity) => state.statuses[entity.id]?.lastSuccessfulAt);
  const lastSuccessfulAt =
    successes.length && successes.every((value) => value !== undefined)
      ? [...successes].sort()[0]
      : undefined;
  const loaded = permitted.every((entity) => state.statuses[entity.id]);
  const unavailable = permitted.some((entity) => state.unavailable[entity.id]);

  const outcome = starting ? null : report(state, entities, inView);
  const latest = useRef(outcome);
  useEffect(() => {
    latest.current = outcome;
  });
  const signature = outcome ? JSON.stringify(outcome) : "";
  // The outcome is announced once as a toast; success is brief, a failure stays until dismissed.
  useEffect(() => {
    const result = latest.current;
    if (!signature || !result) return;
    const message = { key: "sync-result", title: result.title, detail: result.lines };
    if (result.tone === "success") toast.success(message);
    else if (result.tone === "warning") toast.warning({ ...message, duration: 0 });
    else toast.error(message);
    dispatch({ type: "clear" });
  }, [signature]);

  return {
    visible,
    busy,
    cooldownSeconds,
    start,
    revisions: state.revisions,
    lastSuccessfulAt,
    freshness: loaded ? "known" : unavailable ? "unavailable" : "loading",
  } as const;
}
export type WorkflowSync = ReturnType<typeof useWorkflowSync>;
