import { useEffect, useId, useState, type KeyboardEvent, type ReactNode, type Ref } from "react";

export type ComboOption = { id: string; title: string; detail?: string };

/**
 * Accessible autocomplete (WAI-ARIA combobox with a listbox popup). The caller owns searching.
 * Typing never counts as a form edit, Enter never submits, and Escape closes the list before the
 * surrounding dialog.
 */
export function ScheduleCombobox({
  label,
  value,
  onValueChange,
  options,
  onSelect,
  onOpen,
  status,
  error,
  disabled,
  placeholder,
  inputRef,
  maxLength = 100,
  readOnly,
  children,
}: {
  label: string;
  value: string;
  onValueChange(value: string): void;
  options: ComboOption[];
  onSelect(id: string): void;
  onOpen?(): void;
  status?: string | undefined;
  error?: string | undefined;
  disabled?: boolean;
  placeholder?: string;
  inputRef?: Ref<HTMLInputElement>;
  maxLength?: number;
  readOnly?: boolean | undefined;
  children?: ReactNode;
}) {
  const id = useId();
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const expanded = open && options.length > 0 && !disabled;
  const current = active < options.length ? active : -1;
  useEffect(() => {
    if (expanded && current >= 0)
      document.getElementById(`${id}-${current}`)?.scrollIntoView?.({ block: "nearest" });
  }, [current, expanded, id]);
  function show() {
    setOpen(true);
    onOpen?.();
  }
  function choose(option: ComboOption) {
    setActive(-1);
    onSelect(option.id);
  }
  function keyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === "Escape" && expanded) {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
      setActive(-1);
    } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      show();
      const step = event.key === "ArrowDown" ? 1 : -1;
      setActive(Math.max(0, Math.min(current + step, options.length - 1)));
    } else if (event.key === "Enter") {
      event.preventDefault();
      if (expanded && current >= 0) choose(options[current]!);
    }
  }
  return (
    <div className="schedule-combobox">
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        ref={inputRef}
        role="combobox"
        autoComplete="off"
        aria-autocomplete="list"
        aria-expanded={expanded}
        aria-controls={expanded ? `${id}-list` : undefined}
        aria-activedescendant={expanded && current >= 0 ? `${id}-${current}` : undefined}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? `${id}-error` : undefined}
        placeholder={placeholder}
        maxLength={maxLength}
        readOnly={readOnly}
        disabled={disabled}
        value={value}
        onChange={(event) => {
          event.stopPropagation();
          onValueChange(event.target.value);
          setActive(-1);
          show();
        }}
        onFocus={show}
        onClick={show}
        onBlur={() => setOpen(false)}
        onKeyDown={keyDown}
      />
      {expanded ? (
        <ul id={`${id}-list`} role="listbox" aria-label={`${label} results`}>
          {options.map((option, index) => (
            <li
              id={`${id}-${index}`}
              key={option.id}
              role="option"
              aria-selected={index === current}
              onMouseDown={(event) => event.preventDefault()}
              onMouseEnter={() => setActive(index)}
              onClick={() => choose(option)}
            >
              <span>{option.title}</span>
              {option.detail ? <small>{option.detail}</small> : null}
            </li>
          ))}
        </ul>
      ) : null}
      <div role="status" className="supporting">
        {open ? status : null}
      </div>
      {error ? (
        <p id={`${id}-error`} className="schedule-field-error">
          {error}
        </p>
      ) : null}
      {children}
    </div>
  );
}
