import { Button } from "../ui/Action";
import { useRef, useState, type ReactNode } from "react";
import type { DashboardApi, ForecastHighlightColour } from "../api/dashboard";
import { isAccessFailure } from "../api/client";
import { useAction } from "../api/useAction";
import { Failure } from "../ui/Feedback";

const choices = [
  ["NONE", "No colour"],
  ["RED", "Red"],
  ["YELLOW", "Yellow"],
  ["GREEN", "Green"],
] as const;

/** The colours of the loaded grid, and where to send a change. */
export type Highlights = {
  api: DashboardApi;
  entityId: string;
  colour(rowKey: string, month: string): ForecastHighlightColour;
  saved(rowKey: string, month: string, colour: ForecastHighlightColour): void;
  onAccessDenied(): void;
};

/** A grid number that can be highlighted. Colour is display only and never changes an amount. */
export function HighlightCell(props: {
  highlights: Highlights;
  rowKey: string;
  month: string;
  /** Names the number, without the month. */
  label: string;
  monthLabel: string;
  hasNumber: boolean;
  className?: string | undefined;
  /** Sign colour; it belongs to the number, never the cell. */
  numberClass?: string | undefined;
  children: ReactNode;
}) {
  const { highlights, rowKey, month } = props;
  const colour = highlights.colour(rowKey, month);
  const chosen = choices.find(([value]) => value === colour)![1];
  const name = `${props.label} for ${props.monthLabel}`;
  const [open, setOpen] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null);
  const action = useAction(`${highlights.entityId}:${month}:${rowKey}:highlight`);
  const close = () => {
    setOpen(false);
    requestAnimationFrame(() => trigger.current?.focus());
  };
  return (
    <td className={props.className} data-highlight={colour === "NONE" ? undefined : colour}>
      {props.hasNumber || colour !== "NONE" ? (
        <div className="forecast-highlight">
          <Button
            ref={trigger}
            className="forecast-highlight-trigger"
            aria-label={`Highlight ${name}: ${chosen}`}
            title={`Highlight: ${chosen}`}
            aria-expanded={open}
            // While open, keep focus in the choices so this click closes them instead of reopening.
            onMouseDown={(event) => {
              if (open) event.preventDefault();
            }}
            onClick={() => setOpen(!open)}
          >
            <span aria-hidden="true" />
          </Button>
          <div className={props.numberClass}>{props.children}</div>
        </div>
      ) : (
        props.children
      )}
      {open ? (
        <div
          role="group"
          aria-label={`Highlight colour for ${name}`}
          className="forecast-highlight-picker"
          onBlur={(event) => {
            if (!event.currentTarget.contains(event.relatedTarget) && !action.busy) setOpen(false);
          }}
          onKeyDown={(event) => {
            if (event.key === "Escape" && !action.busy) {
              event.preventDefault();
              event.stopPropagation();
              close();
            }
          }}
        >
          {choices.map(([value, text]) => (
            <Button
              key={value}
              data-highlight={value}
              // A colour swatch only; the name is for screen readers and the hover tip.
              aria-label={text}
              title={text}
              autoFocus={value === colour}
              aria-pressed={value === colour}
              aria-disabled={action.busy}
              aria-busy={action.busy}
              // Keeps focus inside the choices in browsers that do not focus a clicked button.
              onMouseDown={(event) => event.preventDefault()}
              onClick={() => {
                if (value === colour) return close();
                void action
                  .run(
                    (signal) =>
                      highlights.api.saveForecastGridHighlight(
                        highlights.entityId,
                        { month, rowKey, colour: value },
                        signal,
                      ),
                    (failure) => {
                      if (isAccessFailure(failure)) highlights.onAccessDenied();
                    },
                  )
                  .then((result) => {
                    if (!result) return;
                    highlights.saved(rowKey, month, value);
                    close();
                  });
              }}
            ></Button>
          ))}
          {action.error ? <Failure error={action.error} /> : null}
        </div>
      ) : null}
    </td>
  );
}
