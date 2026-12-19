import type { ComponentProps } from "react";

type ButtonProps = ComponentProps<"button"> & {
  variant?: "primary" | "secondary" | "tertiary" | "destructive" | "text" | "icon";
  busy?: boolean;
  compact?: boolean;
  /** A quiet destructive command, for example removing a related record. */
  destructive?: boolean;
};

export function Button({
  variant = "secondary",
  type = "button",
  busy,
  disabled,
  compact,
  destructive,
  className,
  ...props
}: ButtonProps) {
  return (
    <button
      {...props}
      type={type}
      title={props.title ?? (variant === "icon" ? props["aria-label"] : undefined)}
      disabled={busy || disabled}
      aria-busy={busy || props["aria-busy"]}
      className={[
        "action",
        variant === "text" ? "text-button" : variant === "destructive" ? "danger" : variant,
        destructive && "destructive",
        compact && "compact-button",
        className,
      ]
        .filter(Boolean)
        .join(" ")}
    />
  );
}

type LinkProps = Omit<ComponentProps<"a">, "href"> & {
  href: string;
  onNavigate?: () => void;
};

export function Link({ onNavigate, onClick, className, ...props }: LinkProps) {
  return (
    <a
      {...props}
      className={["app-link", className].filter(Boolean).join(" ")}
      onClick={(event) => {
        onClick?.(event);
        if (
          !onNavigate ||
          event.defaultPrevented ||
          event.button !== 0 ||
          event.ctrlKey ||
          event.metaKey ||
          event.altKey ||
          event.shiftKey ||
          props.target ||
          props.download
        )
          return;
        event.preventDefault();
        onNavigate();
      }}
    />
  );
}

export function recordPath(
  page: "requests" | "jobs" | "vworkjobs" | "invoices" | "scheduling",
  entity: string,
  id: string,
) {
  return "/" + [page, entity, id].map(encodeURIComponent).join("/");
}
