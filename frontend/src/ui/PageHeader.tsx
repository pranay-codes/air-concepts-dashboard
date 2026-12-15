import { useEffect, useState, type ReactNode } from "react";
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

/** Secondary header actions remain directly visible on larger screens. */
export function ResponsiveSecondaryActions({ children }: { children: ReactNode }) {
  const [mobile, setMobile] = useState(
    () =>
      typeof window.matchMedia === "function" && window.matchMedia("(max-width: 767px)").matches,
  );
  useEffect(() => {
    if (typeof window.matchMedia !== "function") return;
    const media = window.matchMedia("(max-width: 767px)");
    const update = () => setMobile(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, []);
  return mobile ? (
    <details
      className="secondary-actions"
      onKeyDown={(event) => {
        if (event.key === "Escape") {
          event.currentTarget.open = false;
          event.currentTarget.querySelector("summary")?.focus();
        }
      }}
    >
      <summary>More actions</summary>
      <div>{children}</div>
    </details>
  ) : (
    children
  );
}
