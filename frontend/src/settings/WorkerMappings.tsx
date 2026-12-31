import { useState, useCallback } from "react";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi, DispatchWorker } from "../api/dashboard";
import { isAccessFailure } from "../api/client";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Button } from "../ui/Action";
import { Loading, Failure } from "../ui/Feedback";
import { Announce } from "../ui/toast/Toaster";

interface Props {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}

export function WorkerMappings(props: Props) {
  const { api, entity, profile, onAccessDenied } = props;
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.dispatchWorkers(entity.id, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, onAccessDenied],
  );
  const resource = useResource(`workers:${profile.subject}:${entity.id}`, load);
  if (resource.status === "error")
    return <Failure error={resource.error} onRetry={resource.refresh} />;
  if (!resource.data) return <Loading label="Loading vWork worker IDs…" />;
  return <Editor {...props} initial={resource.data} />;
}

function Editor({
  api,
  entity,
  profile,
  onDirty,
  onAccessDenied,
  initial,
}: Props & { initial: DispatchWorker[] }) {
  const [workers, setWorkers] = useState(initial);
  const [employee, setEmployee] = useState("");
  const [worker, setWorker] = useState("");
  const [saved, setSaved] = useState(false);
  const action = useAction(`worker-save:${profile.subject}:${entity.id}`);
  const selected = workers.find((w) => w.employeeId === employee);
  const dirty = worker !== (selected?.workerId ?? "");
  async function save() {
    if (!employee || !dirty || action.busy) return;
    const result = await action.run(
      (signal) => api.saveDispatchWorker(entity.id, employee, worker || null, signal),
      (failure) => {
        if (isAccessFailure(failure)) onAccessDenied();
      },
    );
    if (result) {
      setWorkers(result);
      setSaved(true);
      onDirty(false);
    }
  }
  function select(id: string) {
    setEmployee(id);
    setWorker(workers.find((w) => w.employeeId === id)?.workerId ?? "");
    setSaved(false);
    onDirty(false);
  }
  return (
    <form
      className="card settings-form"
      aria-label={`Worker mappings for ${entity.displayName}`}
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <h3>{entity.displayName} vWork workers</h3>
      <p>
        Enter the worker ID from vWork for each employee. Leave it blank to remove a mapping. Group
        membership is checked when scheduling.
      </p>
      <label>
        Employee
        <select
          value={employee}
          disabled={dirty || action.busy}
          onChange={(e) => select(e.target.value)}
        >
          <option value="">Choose an employee</option>
          {workers.map((w) => (
            <option key={w.employeeId} value={w.employeeId}>
              {w.employeeName} ({w.workerId ?? "Not mapped"})
            </option>
          ))}
        </select>
      </label>
      {selected ? (
        <>
          <label>
            vWork worker ID
            <input
              inputMode="numeric"
              pattern="[1-9][0-9]{0,31}"
              maxLength={32}
              value={worker}
              disabled={action.busy}
              onChange={(e) => {
                setWorker(e.target.value);
                setSaved(false);
                onDirty(e.target.value !== (selected.workerId ?? ""));
              }}
            />
          </label>
          <Button type="submit" variant="primary" disabled={!dirty} busy={action.busy}>
            {action.busy ? "Saving…" : "Save worker mapping"}
          </Button>
          {dirty ? (
            <Button variant="text" disabled={action.busy} onClick={() => select(employee)}>
              Cancel
            </Button>
          ) : null}
        </>
      ) : null}
      {saved ? <Announce message="Worker mapping saved." /> : null}
      {action.error ? <Failure error={action.error} /> : null}
    </form>
  );
}
