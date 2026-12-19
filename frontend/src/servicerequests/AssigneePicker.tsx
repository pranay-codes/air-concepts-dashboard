import { Button } from "../ui/Action";
import { useCallback } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import type { Person } from "./contracts";

/**
 * Who the request is with. Anyone who can see the request may hand it to another active person; the server keeps the
 * choice until the request moves to its next step. The staff list comes from the entity's request settings.
 */
export function AssigneePicker({
  api,
  entityId,
  assignee,
  disabled,
  onChange,
}: {
  api: DashboardApi;
  entityId: string;
  assignee: Person | null;
  disabled: boolean;
  onChange(personId: string): void;
}) {
  const load = useCallback(
    (signal: AbortSignal) => api.serviceRequests!.settings(entityId, signal),
    [api, entityId],
  );
  const staff = useResource(JSON.stringify(["request-settings", entityId]), load);
  const people = staff.data?.staff ?? [];
  const listed = !assignee || people.some((person) => person.id === assignee.id);
  return (
    <>
      <select
        aria-label="Assignee"
        className="assignee-select"
        value={assignee?.id ?? ""}
        disabled={disabled || !staff.data}
        onChange={(event) => {
          if (event.target.value) onChange(event.target.value);
        }}
      >
        {assignee === null ? (
          <option value="" disabled>
            Unassigned
          </option>
        ) : null}
        {!listed && assignee ? (
          <option value={assignee.id} disabled>
            {assignee.name} (inactive)
          </option>
        ) : null}
        {people.map((person) => (
          <option key={person.id} value={person.id}>
            {person.name}
          </option>
        ))}
      </select>
      {staff.error ? (
        <Button variant="text" onClick={staff.refresh}>
          Retry staff list
        </Button>
      ) : null}
    </>
  );
}
