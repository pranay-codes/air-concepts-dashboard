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
        const [mappings, available] = await Promise.all([
          api.dispatchWorkers(entity.id, signal),
          api.availableVworkWorkers(entity.id, signal),
        ]);
        return { mappings, available };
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
  if (!resource.data) return <Loading label="Loading vWork workers…" />;
  return <Editor {...props} initial={resource.data.mappings} available={resource.data.available} />;
}

function Editor({
  api,
  entity,
  profile,
  onDirty,
  onAccessDenied,
  initial,
  available,
}: Props & { initial: DispatchWorker[]; available: { id: string; name: string }[] }) {
  const [workers, setWorkers] = useState(initial);
  const [employee, setEmployee] = useState("");
  const [worker, setWorker] = useState("");
  const [saved, setSaved] = useState(false);
  const action = useAction(`worker-save:${profile.subject}:${entity.id}`);
  const selected = workers.find((w) => w.employeeId === employee);
  const nameOf = (id: string) =>
    available.find((w) => w.id === id)?.name ?? `Worker ${id} (not in vWork's list)`;
  const holder = (id: string) =>
    workers.find((w) => w.workerId === id && w.employeeId !== employee)?.employeeName;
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
        Choose the vWork worker for each employee, so scheduled jobs are assigned to them in vWork.
        The list shows people in this entity&apos;s vWork group who can use the vWork mobile app.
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
              {w.employeeName} ({w.workerId ? nameOf(w.workerId) : "Not mapped"})
            </option>
          ))}
        </select>
      </label>
      {selected ? (
        <>
          <label>
            vWork worker
            <select
              value={worker}
              disabled={action.busy}
              onChange={(e) => {
                setWorker(e.target.value);
                setSaved(false);
                onDirty(e.target.value !== (selected.workerId ?? ""));
              }}
            >
              <option value="">Not mapped</option>
              {selected.workerId && !available.some((w) => w.id === selected.workerId) ? (
                <option value={selected.workerId}>{nameOf(selected.workerId)}</option>
              ) : null}
              {available.map((w) => (
                <option key={w.id} value={w.id} disabled={!!holder(w.id)}>
                  {w.name}
                  {holder(w.id) ? ` (mapped to ${holder(w.id)})` : ""}
                </option>
              ))}
            </select>
          </label>
          {available.length ? null : (
            <p className="supporting">
              No workers were found. Add them to this entity&apos;s vWork group in vWork, then
              reload.
            </p>
          )}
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
