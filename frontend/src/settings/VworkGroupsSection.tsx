import { Button } from "../ui/Action";
import { useCallback, useState, type FormEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity, EntityVworkGroup, Profile, VworkGroup } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { Announce } from "../ui/toast/Toaster";

interface Props {
  api: DashboardApi;
  entity: Entity;
  profile: Profile;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
}

interface Loaded {
  available: VworkGroup[];
  mapped: EntityVworkGroup[];
}

/** GL-COMPLETE-01: a vWork group identifies the entity that owns a job. */
export function VworkGroupsSection(props: Props) {
  const { api, entity, profile, onAccessDenied } = props;
  const load = useCallback(
    async (signal: AbortSignal): Promise<Loaded> => {
      try {
        const [available, mapped] = await Promise.all([
          api.vworkGroups(signal),
          api.entityVworkGroups(entity.id, signal),
        ]);
        return { available, mapped };
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entity.id, onAccessDenied],
  );
  const resource = useResource(`vwork-groups:${profile.subject}:${entity.id}`, load);
  return (
    <>
      {resource.status === "loading" ? (
        <Loading label={`Loading ${entity.displayName} vWork groups…`} />
      ) : null}
      {resource.status === "error" ? (
        <Failure error={resource.error} onRetry={resource.refresh} />
      ) : null}
      {resource.data ? <GroupsForm {...props} initial={resource.data} /> : null}
    </>
  );
}

function GroupsForm({
  api,
  entity,
  profile,
  onDirty,
  onAccessDenied,
  initial,
}: Props & { initial: Loaded }) {
  const [selected, setSelected] = useState(
    () => new Set(initial.mapped.map((item) => item.groupId)),
  );
  const [saved, setSaved] = useState(false);
  const action = useAction(`vwork-groups-save:${profile.subject}:${entity.id}`);
  const prefix = `vwork-groups-${entity.id}`;
  // Groups this entity already holds stay listed even if vWork no longer returns them, so they can be removed.
  const known = new Map(initial.available.map((group) => [group.groupId, group]));
  for (const item of initial.mapped)
    if (!known.has(item.groupId))
      known.set(item.groupId, {
        groupId: item.groupId,
        name: item.name ?? item.groupId,
        entityId: entity.id,
      });
  const groups = [...known.values()].sort((a, b) => a.name.localeCompare(b.name));

  function toggle(groupId: string, checked: boolean) {
    setSelected((current) => {
      const next = new Set(current);
      if (checked) next.add(groupId);
      else next.delete(groupId);
      return next;
    });
    setSaved(false);
    onDirty(true);
  }
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const chosen = groups.filter((group) => selected.has(group.groupId));
    const summary = chosen.length ? chosen.map((group) => group.name).join(", ") : "no groups";
    if (!window.confirm(`Map ${summary} to ${entity.displayName}?`)) return;
    const body = {
      groups: chosen
        .map((group) => ({ groupId: group.groupId, name: group.name }))
        .sort((a, b) => a.groupId.localeCompare(b.groupId)),
    };
    const result = await action.run(
      (signal) => api.saveEntityVworkGroups(entity.id, body, signal),
      (failure) => {
        if (isAccessFailure(failure)) onAccessDenied();
      },
    );
    if (result) {
      setSelected(new Set(result.map((item) => item.groupId)));
      setSaved(true);
      onDirty(false);
    }
  }
  return (
    <form
      className="card settings-form"
      aria-label={`vWork groups for ${entity.displayName}`}
      onSubmit={submit}
      noValidate
    >
      <h3>{entity.displayName} vWork groups</h3>
      <p id={`${prefix}-help`}>
        Choose the vWork groups whose jobs belong to {entity.displayName}. Completed jobs in these
        groups are matched to quotes by the quote reference. Each group can belong to only one
        entity.
      </p>
      {groups.length === 0 ? <p>No vWork groups were found. Check the vWork connection.</p> : null}
      <fieldset aria-describedby={`${prefix}-help`}>
        <legend>vWork groups</legend>
        {groups.map((group) => {
          const elsewhere = Boolean(group.entityId && group.entityId !== entity.id);
          const id = `${prefix}-${group.groupId}`;
          return (
            <div key={group.groupId} className="checkbox-row">
              <input
                id={id}
                type="checkbox"
                checked={selected.has(group.groupId)}
                disabled={action.busy || elsewhere}
                aria-describedby={elsewhere ? `${id}-note` : undefined}
                onChange={(event) => toggle(group.groupId, event.target.checked)}
              />{" "}
              <label htmlFor={id} className="checkbox-label">
                {group.name}
              </label>
              {elsewhere ? (
                <span id={`${id}-note`} className="muted">
                  {" "}
                  Mapped to another entity
                </span>
              ) : null}
            </div>
          );
        })}
      </fieldset>
      {action.error ? <Failure error={action.error} /> : null}
      {saved ? <Announce message="vWork groups saved." /> : null}
      <Button variant="primary" type="submit" busy={action.busy}>
        {action.busy ? "Saving…" : "Save vWork groups"}
      </Button>
    </form>
  );
}
