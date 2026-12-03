import { createContext, useContext, useEffect, useRef } from "react";

/** Counts the syncs that have finished for each entity ID, so mounted pages know when to reload. */
export type SyncRevisions = Readonly<Record<string, number>>;
export const SyncRevisionContext = createContext<SyncRevisions>({});

/**
 * Reloads when a sync of the entity (or of any entity, when none is given) finishes. Switching entity is not a sync: the
 * page's own resource key already loads the new entity.
 */
export function useRevalidateOn(
  revisions: SyncRevisions,
  entityId: string | null,
  revalidate: () => void,
) {
  const revision = entityId
    ? (revisions[entityId] ?? 0)
    : Object.values(revisions).reduce((total, value) => total + value, 0);
  const seen = useRef({ entityId, revision });
  useEffect(() => {
    const previous = seen.current;
    seen.current = { entityId, revision };
    if (previous.entityId === entityId && previous.revision !== revision) revalidate();
  }, [entityId, revision, revalidate]);
}

export function useRefreshOnSync(revalidate: () => void, entityId: string | null) {
  useRevalidateOn(useContext(SyncRevisionContext), entityId, revalidate);
}
