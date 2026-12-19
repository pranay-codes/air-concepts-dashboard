import { Button } from "./Action";
import { useEffect, useId, useRef, useState } from "react";
import "./actionMenu.css";

export type MenuAction = {
  label: string;
  /** The accessible name, when the label alone does not say which record it acts on. */
  name: string;
  disabled?: boolean;
  destructive?: boolean;
  run(): void;
};

/** Secondary actions behind one button. Escape and moving focus away close it. */
export function ActionMenu({
  label,
  actions,
  disabled = false,
  className = "",
}: {
  label: string;
  actions: MenuAction[];
  disabled?: boolean;
  className?: string;
}) {
  const [open, setOpen] = useState(false);
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!open) return;
    const outside = (event: Event) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", outside);
    document.addEventListener("focusin", outside);
    return () => {
      document.removeEventListener("pointerdown", outside);
      document.removeEventListener("focusin", outside);
    };
  }, [open]);
  return (
    <div
      ref={root}
      className={`action-menu ${className}`}
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !open) return;
        // Closes the menu only, not a dialog around it.
        event.stopPropagation();
        setOpen(false);
        trigger.current?.focus();
      }}
    >
      <Button
        ref={trigger}
        type="button"
        variant="icon"
        className="action-menu-trigger"
        aria-label={label}
        aria-expanded={open}
        aria-controls={open ? id : undefined}
        disabled={disabled}
        onClick={() => setOpen(!open)}
      >
        <span aria-hidden="true">⋯</span>
      </Button>
      {open ? (
        <div id={id} className="action-menu-items">
          {actions.map((action) => (
            <Button
              key={action.label}
              type="button"
              variant="text"
              destructive={action.destructive}
              aria-label={action.name}
              disabled={action.disabled}
              onClick={() => {
                setOpen(false);
                // A dialog opened by the action returns focus here when it closes.
                trigger.current?.focus();
                action.run();
              }}
            >
              {action.label}
            </Button>
          ))}
        </div>
      ) : null}
    </div>
  );
}
