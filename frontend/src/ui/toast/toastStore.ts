import { useSyncExternalStore } from "react";

export type ToastTone = "success" | "information" | "warning" | "error";

export interface ToastItem {
  /** Same key = same notification: it is refreshed, never duplicated. */
  key: string;
  tone: ToastTone;
  title: string;
  detail?: string[];
  /** Milliseconds until it dismisses itself; undefined means it stays until dismissed. */
  duration?: number;
  /** Bumped when a duplicate refreshes the toast so its timer restarts. */
  revision: number;
}

export interface ToastInput {
  key?: string;
  title: string;
  detail?: string[];
  /** Override the default duration; 0 makes it persistent. */
  duration?: number;
}

/** Notification standard: docs/notification-standard.md */
export const DEFAULT_DURATION = { success: 5000, information: 5000, warning: 8000 } as const;
export const MAX_VISIBLE = 3;

let items: ToastItem[] = [];
const listeners = new Set<() => void>();
const emit = () => listeners.forEach((listener) => listener());

function durationFor(tone: ToastTone, requested?: number): number | undefined {
  if (requested !== undefined) return requested > 0 ? requested : undefined;
  return tone === "error" ? undefined : DEFAULT_DURATION[tone];
}

function show(tone: ToastTone, input: ToastInput): string {
  const key = input.key ?? `${tone}:${input.title}:${(input.detail ?? []).join("|")}`;
  const existing = items.find((item) => item.key === key);
  const next: ToastItem = {
    key,
    tone,
    title: input.title,
    detail: input.detail?.length ? input.detail : undefined,
    duration: durationFor(tone, input.duration),
    revision: (existing?.revision ?? 0) + 1,
  };
  items = existing
    ? items.map((item) => (item.key === key ? next : item))
    : [...items, next].slice(-MAX_VISIBLE);
  emit();
  return key;
}

export const toast = {
  success: (input: ToastInput | string) => show("success", normalise(input)),
  info: (input: ToastInput | string) => show("information", normalise(input)),
  warning: (input: ToastInput | string) => show("warning", normalise(input)),
  error: (input: ToastInput | string) => show("error", normalise(input)),
  dismiss(key: string) {
    if (!items.some((item) => item.key === key)) return;
    items = items.filter((item) => item.key !== key);
    emit();
  },
  clear() {
    if (!items.length) return;
    items = [];
    emit();
  },
};

const normalise = (input: ToastInput | string): ToastInput =>
  typeof input === "string" ? { title: input } : input;

export function useToasts(): ToastItem[] {
  return useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => items,
    () => items,
  );
}
