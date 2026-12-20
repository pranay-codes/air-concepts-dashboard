import { act, fireEvent, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MAX_VISIBLE, toast } from "./toastStore";

const toasts = () => document.querySelectorAll(".toaster .toast");

describe("notification standard: toasts", () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it("announces success politely and dismisses it after five seconds", () => {
    act(() => void toast.success("Saved."));
    expect(screen.getByRole("status")).toHaveTextContent("Saved.");
    act(() => void vi.advanceTimersByTime(4900));
    expect(toasts()).toHaveLength(1);
    act(() => void vi.advanceTimersByTime(200));
    expect(toasts()).toHaveLength(0);
  });

  it("keeps an error until it is dismissed and announces it as an alert", () => {
    act(() => void toast.error({ title: "Sync failed.", detail: ["Xero: not connected"] }));
    act(() => void vi.advanceTimersByTime(60_000));
    expect(screen.getByRole("alert")).toHaveTextContent("Sync failed.");
    expect(screen.getByRole("alert")).toHaveTextContent("Xero: not connected");
    fireEvent.click(screen.getByRole("button", { name: "Dismiss notification: Sync failed." }));
    expect(toasts()).toHaveLength(0);
  });

  it("shows a warning for eight seconds and labels its tone in text", () => {
    act(() => void toast.warning("Try again soon."));
    expect(screen.getByRole("status")).toHaveTextContent("Warning: Try again soon.");
    act(() => void vi.advanceTimersByTime(7900));
    expect(toasts()).toHaveLength(1);
    act(() => void vi.advanceTimersByTime(200));
    expect(toasts()).toHaveLength(0);
  });

  it("does not duplicate a repeated notification and restarts its timer", () => {
    act(() => void toast.success({ key: "k", title: "Saved." }));
    act(() => void vi.advanceTimersByTime(4000));
    act(() => void toast.success({ key: "k", title: "Saved." }));
    expect(toasts()).toHaveLength(1);
    act(() => void vi.advanceTimersByTime(4000));
    expect(toasts()).toHaveLength(1);
    act(() => void vi.advanceTimersByTime(1100));
    expect(toasts()).toHaveLength(0);
  });

  it("limits the stack, dropping the oldest", () => {
    act(() => {
      for (let i = 1; i <= MAX_VISIBLE + 2; i += 1) toast.info(`Message ${i}`);
    });
    expect(toasts()).toHaveLength(MAX_VISIBLE);
    expect(screen.queryByText("Message 1")).toBeNull();
    expect(screen.getByText(`Message ${MAX_VISIBLE + 2}`)).toBeInTheDocument();
  });

  it("pauses while hovered and closes on Escape", () => {
    act(() => void toast.success("Saved."));
    const item = toasts()[0]!;
    fireEvent.pointerEnter(item, { pointerType: "mouse" });
    act(() => void vi.advanceTimersByTime(30_000));
    expect(toasts()).toHaveLength(1);
    fireEvent.pointerLeave(item);
    act(() => void vi.advanceTimersByTime(5100));
    expect(toasts()).toHaveLength(0);
    act(() => void toast.success("Again."));
    fireEvent.keyDown(toasts()[0]!, { key: "Escape" });
    expect(toasts()).toHaveLength(0);
  });
});
