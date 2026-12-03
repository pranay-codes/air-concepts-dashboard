import { render } from "@testing-library/react";
import type { ReactElement } from "react";
import { SyncRevisionContext, type SyncRevisions } from "../sync/syncRevision";

/** Renders a page and lets a test report that a workflow sync has finished. The page keeps the same props throughout. */
export function renderWithSync(element: ReactElement) {
  const wrap = (revisions: SyncRevisions) => (
    <SyncRevisionContext.Provider value={revisions}>{element}</SyncRevisionContext.Provider>
  );
  const view = render(wrap({}));
  return { ...view, finishSync: (revisions: SyncRevisions) => view.rerender(wrap(revisions)) };
}
