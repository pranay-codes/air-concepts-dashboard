import type { ReactNode } from "react";
import "./page.css";

export interface PageHeaderProps {
  title: string;
  headingId?: string;
  /** Set to -1 when the page moves focus to its heading. */
  headingTabIndex?: number;
  /** The line under the title: the entity, then what the page covers. */
  context?: ReactNode;
  /** Freshness lines under the context, such as when data was last synced. */
  meta?: ReactNode;
  actions?: ReactNode;
}

/**
 * Page header in the Forecast screen's pattern (UI-ALIGN-01): title, context and freshness on the left,
 * page actions grouped on the right, wrapping below the heading on narrow screens.
 */
export function PageHeader({
  title,
  headingId,
  headingTabIndex,
  context,
  meta,
  actions,
}: PageHeaderProps) {
  return (
    <header className="page-header">
      <div className="page-heading">
        <h1 id={headingId} tabIndex={headingTabIndex}>
          {title}
        </h1>
        {context ? <p>{context}</p> : null}
        {meta}
      </div>
      {actions ? <div className="page-actions">{actions}</div> : null}
    </header>
  );
}
