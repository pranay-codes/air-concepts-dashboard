import { useCallback, useEffect, useState, type Ref } from "react";
import { isAccessFailure } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure } from "../ui/Feedback";
import type { ScheduleChoice } from "./contracts";
import { ScheduleCombobox } from "./ScheduleCombobox";

const MORE = "more-results";

/** Autocomplete over the bounded local job or quote search; every matching page stays reachable. */
export function ScheduleLookup({
  api,
  entityId,
  type,
  label,
  onChoose,
  onAccessDenied,
  error,
  inputRef,
}: {
  api: DashboardApi;
  entityId: string;
  type: "JOBS" | "QUOTES";
  label: string;
  onChoose(choice: ScheduleChoice): void;
  onAccessDenied(): void;
  error?: string;
  inputRef?: Ref<HTMLInputElement>;
}) {
  const [text, setText] = useState("");
  const [search, setSearch] = useState("");
  const [pages, setPages] = useState(1);
  const [wanted, setWanted] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(text.trim());
      setPages(1);
    }, 300);
    return () => clearTimeout(timer);
  }, [text]);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        const items: ScheduleChoice[] = [];
        let more = false;
        for (let page = 1; page <= pages && !signal.aborted; page++) {
          const result = await api.scheduleChoices(entityId, type, search, page, signal);
          items.push(...result.items);
          more = result.more;
          if (!more) break;
        }
        return { items, more };
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, entityId, type, search, pages, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["schedule-lookup", entityId, type, search, pages]),
    load,
    wanted,
  );
  const items = resource.data?.items ?? [];
  return (
    <ScheduleCombobox
      label={label}
      placeholder={`Number or customer name`}
      inputRef={inputRef}
      error={error}
      value={text}
      onValueChange={setText}
      onOpen={() => setWanted(true)}
      options={[
        ...items.map((item) => ({
          id: item.id,
          title: `${item.label} · ${item.customerName || "Customer not recorded"}`,
          detail: [item.siteAddress, item.description, item.schedulingStatus]
            .filter(Boolean)
            .join(" · "),
        })),
        ...(resource.data?.more ? [{ id: MORE, title: "Show more results" }] : []),
      ]}
      onSelect={(id) => {
        if (id === MORE) return setPages((value) => value + 1);
        const choice = items.find((item) => item.id === id);
        if (!choice) return;
        setText("");
        onChoose(choice);
      }}
      status={
        resource.status === "loading"
          ? "Searching…"
          : resource.status === "success" && !items.length
            ? "No matching records."
            : undefined
      }
    >
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry search" />
      ) : null}
    </ScheduleCombobox>
  );
}
