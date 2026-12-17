import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { levelMeta, levelOrder, type PermissionLevel } from "./permissionContracts";

const paths: Record<PermissionLevel | "LOCK" | "CHEVRON", string> = {
  READ_WRITE: "M3 8.5l3.2 3.2L13 4.8",
  READ_ONLY:
    "M1.5 8S4 3.5 8 3.5 14.5 8 14.5 8 12 12.5 8 12.5 1.5 8 1.5 8zM8 6.2a1.8 1.8 0 100 3.6 1.8 1.8 0 000-3.6z",
  NO_ACCESS: "M8 2a6 6 0 100 12A6 6 0 008 2zM3.8 3.8l8.4 8.4",
  LOCK: "M4.5 7V5.5a3.5 3.5 0 017 0V7M3.5 7h9v6.5h-9z",
  CHEVRON: "M4 6l4 4 4-4",
};
export function PermissionIcon({ name }: { name: keyof typeof paths }) {
  return (
    <svg
      viewBox="0 0 16 16"
      width="14"
      height="14"
      aria-hidden="true"
      focusable="false"
      className="perm-icon"
    >
      <path
        d={paths[name]}
        fill="none"
        stroke="currentColor"
        strokeWidth="1.6"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

/** Non-editable badge used for Directors and inactive users. */
export function LockedBadge({ level, director }: { level: PermissionLevel; director: boolean }) {
  return (
    <span className={`perm-badge perm-${levelMeta[level].tone} perm-locked`}>
      <PermissionIcon name={director ? "LOCK" : level} />
      {director ? "Director access" : levelMeta[level].label}
    </span>
  );
}

type Props = {
  level: PermissionLevel;
  saved: PermissionLevel;
  /** Accessible name, for example "Scheduling permission for Employee". */
  name: string;
  disabled?: boolean;
  onChange(level: PermissionLevel): void;
};

/** Compact badge that opens a menu of the three permission levels. */
export function PermissionBadge({ level, saved, name, disabled, onChange }: Props) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLSpanElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const menuId = useId();
  const modified = level !== saved;
  useEffect(() => {
    if (!open) return;
    root.current?.querySelector<HTMLElement>('[aria-checked="true"]')?.focus();
    const away = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", away);
    return () => document.removeEventListener("mousedown", away);
  }, [open]);
  function close() {
    setOpen(false);
    trigger.current?.focus();
  }
  function key(event: KeyboardEvent) {
    const items = [
      ...(root.current?.querySelectorAll<HTMLElement>('[role="menuitemradio"]') ?? []),
    ];
    const at = items.indexOf(document.activeElement as HTMLElement);
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      close();
    } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      const step = event.key === "ArrowDown" ? 1 : -1;
      items[(at + step + items.length) % items.length]?.focus();
    } else if (event.key === "Tab") setOpen(false);
  }
  return (
    <span className="perm-cell" ref={root} onKeyDown={open ? key : undefined}>
      <button
        ref={trigger}
        type="button"
        className={`perm-badge perm-${levelMeta[level].tone}${modified ? " perm-modified" : ""}`}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        aria-label={`${name}: ${levelMeta[level].label}${modified ? " (modified)" : ""}`}
        disabled={disabled}
        onClick={() => setOpen(!open)}
      >
        <PermissionIcon name={level} />
        {levelMeta[level].label}
        {modified && <span className="perm-dot" aria-hidden="true" title="Modified" />}
        <PermissionIcon name="CHEVRON" />
      </button>
      {open && (
        <div className="perm-menu" role="menu" id={menuId} aria-label={name}>
          {levelOrder.map((option) => (
            <button
              key={option}
              type="button"
              role="menuitemradio"
              aria-checked={option === level}
              className={`perm-${levelMeta[option].tone}`}
              onClick={() => {
                onChange(option);
                close();
              }}
            >
              <PermissionIcon name={option} />
              {levelMeta[option].label}
              {option === level && <span aria-hidden="true"> ✓</span>}
            </button>
          ))}
        </div>
      )}
    </span>
  );
}
