import { useEffect, useRef, useState, useSyncExternalStore } from "react";
import { Button } from "../Action";
import { toast, useToasts, type ToastItem, type ToastTone } from "./toastStore";
import "./toast.css";

const icons: Record<ToastTone, string> = {
  success: "✓",
  information: "i",
  warning: "!",
  error: "!",
};
const toneLabels: Record<ToastTone, string> = {
  success: "Success",
  information: "Information",
  warning: "Warning",
  error: "Error",
};

function ToastView({ item }: { item: ToastItem }) {
  const [paused, setPaused] = useState(false);
  const remaining = useRef(item.duration);
  const startedAt = useRef(0);

  // A refreshed duplicate restarts the countdown.
  useEffect(() => {
    remaining.current = item.duration;
  }, [item.revision, item.duration]);

  useEffect(() => {
    if (paused || remaining.current === undefined) return;
    startedAt.current = Date.now();
    const timer = setTimeout(() => toast.dismiss(item.key), remaining.current);
    return () => {
      clearTimeout(timer);
      if (remaining.current !== undefined)
        remaining.current = Math.max(0, remaining.current - (Date.now() - startedAt.current));
    };
  }, [item.key, item.revision, paused]);

  const urgent = item.tone === "error";
  return (
    <div
      className={`toast ${item.tone}`}
      role={urgent ? "alert" : "status"}
      onPointerEnter={(event) => setPaused(event.pointerType === "mouse")}
      onPointerLeave={() => setPaused(false)}
      onFocus={() => setPaused(true)}
      onBlur={() => setPaused(false)}
      onKeyDown={(event) => {
        if (event.key === "Escape") toast.dismiss(item.key);
      }}
    >
      <span className="toast-icon" aria-hidden="true">
        {icons[item.tone]}
      </span>
      <div className="toast-body">
        <p className="toast-title">
          <span className="visually-hidden">{toneLabels[item.tone]}: </span>
          {item.title}
        </p>
        {item.detail ? (
          <ul className="toast-detail">
            {item.detail.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
        ) : null}
      </div>
      <Button
        variant="icon"
        className="toast-dismiss"
        aria-label={`Dismiss notification: ${item.title}`}
        onClick={() => toast.dismiss(item.key)}
      >
        <span aria-hidden="true">✕</span>
      </Button>
    </div>
  );
}

/** Only one Toaster shows at a time, so a second mount (or a test harness) never duplicates notifications. */
const mounted: object[] = [];
const watchers = new Set<() => void>();
const notify = () => watchers.forEach((watch) => watch());
function useIsActive() {
  const [token] = useState(() => ({}));
  useEffect(() => {
    mounted.push(token);
    notify();
    return () => {
      mounted.splice(mounted.indexOf(token), 1);
      notify();
    };
  }, [token]);
  return useSyncExternalStore(
    (watch) => {
      watchers.add(watch);
      return () => watchers.delete(watch);
    },
    () => mounted[0] === token,
    () => false,
  );
}

/** The one place notifications appear. Mount in the signed-in workspace. */
export function Toaster() {
  const items = useToasts();
  const active = useIsActive();
  if (!active) return null;
  return (
    <div className="toaster" aria-label="Notifications" role="region">
      {items.map((item) => (
        <ToastView key={item.key} item={item} />
      ))}
    </div>
  );
}

/**
 * Shows a toast when it renders with a new message and renders nothing itself. Lets a component that keeps its
 * outcome in state announce it without moving the page.
 */
export function Announce({
  message,
  tone = "success",
}: {
  message: string;
  tone?: "success" | "information" | "warning";
}) {
  useEffect(() => {
    const show = tone === "information" ? toast.info : toast[tone];
    show({ title: message });
  }, [message, tone]);
  return null;
}
