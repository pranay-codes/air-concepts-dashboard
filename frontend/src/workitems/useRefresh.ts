import { useState } from "react";
import { ApiError, apiMessage } from "../api/client";
import type { Entity } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";

type Target = Pick<Entity, "id" | "displayName">;

/**
 * Runs the same sync as "Sync now" and automatic sync for each entity in view, and returns what the user should be told.
 * A user who may not sync is told nothing: for them a refresh is a reload.
 */
async function pullLatest(api: DashboardApi, entities: Target[], signal: AbortSignal) {
  const problems: string[] = [];
  const several = entities.length > 1;
  for (const entity of entities) {
    try {
      await api.refreshGreenLine(entity.id, signal);
    } catch (error) {
      if (signal.aborted) throw error;
      const code = error instanceof ApiError ? error.code : undefined;
      if (error instanceof ApiError && error.status === 403) continue;
      if (several && code === "GREEN_LINE_DISABLED") continue;
      problems.push(several ? `${entity.displayName}: ${apiMessage(error)}` : apiMessage(error));
    }
  }
  return problems.join(" ");
}

/**
 * GL-STATUS-09: a page's Refresh button pulls the latest from Xero and vWork, then reloads the page. The page reloads even
 * when the pull is refused or fails.
 */
export function useRefresh(
  api: DashboardApi,
  scope: string,
  entities: Target[],
  reload: () => void,
) {
  const action = useAction(scope);
  const [shown, setShown] = useState({ scope, message: "" });
  async function run() {
    setShown({ scope, message: "" });
    const message = await action.run((signal) => pullLatest(api, entities, signal));
    if (message === undefined) return;
    setShown({ scope, message });
    reload();
  }
  return {
    busy: action.busy,
    message: shown.scope === scope ? shown.message : "",
    clear: () => setShown({ scope, message: "" }),
    run,
  };
}
