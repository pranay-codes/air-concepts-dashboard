import { useCallback, useState } from "react";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure, Loading, Notice } from "../ui/Feedback";
import {
  isPermissionLevel,
  type PermissionChange,
  type PermissionLevel,
} from "./permissionContracts";
import "./permissions.css";

type Props = { api: DashboardApi; onDirty(value: boolean): void };
const labels: Record<PermissionLevel, string> = {
  READ_WRITE: "🟢 Read & Write",
  READ_ONLY: "🔵 Read Only",
  NO_ACCESS: "⚪ No Access",
};

export function PermissionSettings({ api, onDirty }: Props) {
  const load = useCallback((signal: AbortSignal) => api.permissions(signal), [api]);
  const resource = useResource("permissions", load);
  const [changes, setChanges] = useState<PermissionChange[]>([]);
  const [search, setSearch] = useState("");
  const [selectedUser, setSelectedUser] = useState("");
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");
  const [failed, setFailed] = useState(false);
  const matrix = resource.data;
  function change(
    userId: string,
    moduleId: string,
    previous: PermissionLevel,
    level: PermissionLevel,
  ) {
    const next = changes.filter((c) => c.userId !== userId || c.moduleId !== moduleId);
    if (level !== previous) next.push({ userId, moduleId, previous, level });
    setChanges(next);
    onDirty(next.length > 0);
    setMessage("");
  }
  async function save() {
    setSaving(true);
    setFailed(false);
    try {
      await api.savePermissions(changes);
      setChanges([]);
      onDirty(false);
      resource.refresh();
      setMessage("Permissions saved.");
    } catch {
      setFailed(true);
    } finally {
      setSaving(false);
    }
  }
  const term = search.trim().toLowerCase();
  const users = matrix?.users.filter((user) => !selectedUser || selectedUser === user.id) ?? [];
  const modules =
    matrix?.modules.filter(
      (module) =>
        !term ||
        module.label.toLowerCase().includes(term) ||
        module.group.toLowerCase().includes(term) ||
        users.some((user) => user.displayName.toLowerCase().includes(term)),
    ) ?? [];
  const shownUsers =
    term &&
    !modules.some(
      (module) =>
        module.label.toLowerCase().includes(term) || module.group.toLowerCase().includes(term),
    )
      ? users.filter((user) => user.displayName.toLowerCase().includes(term))
      : users;
  return (
    <section aria-labelledby="permissions-title">
      <h2 id="permissions-title">Permissions</h2>
      <p>Directors always have full access. Changes apply to each user across entities.</p>
      <div className="permissions-filters">
        <label>
          Search users or modules{" "}
          <input value={search} onChange={(event) => setSearch(event.target.value)} />
        </label>
        <label>
          Show user{" "}
          <select value={selectedUser} onChange={(event) => setSelectedUser(event.target.value)}>
            <option value="">All users</option>
            {matrix?.users.map((user) => (
              <option key={user.id} value={user.id}>
                {user.displayName}
              </option>
            ))}
          </select>
        </label>
      </div>
      {message && <Notice tone="success">{message}</Notice>}
      {failed && (
        <Notice tone="warning">
          Permissions could not be saved. Refresh and check for conflicting changes.
        </Notice>
      )}
      {resource.status === "loading" && <Loading label="Loading permissions…" />}
      {resource.status === "error" && <Failure error={resource.error} onRetry={resource.refresh} />}
      {matrix && (
        <div
          className="permissions-scroll"
          role="region"
          aria-label="Permission matrix"
          tabIndex={0}
        >
          <table className="permissions-table">
            <caption className="visually-hidden">Permissions by module and user</caption>
            <thead>
              <tr>
                <th scope="col">Module</th>
                {shownUsers.map((user) => (
                  <th scope="col" key={user.id}>
                    {user.displayName}
                    {!user.active && " (Inactive)"}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {modules.map((module) => (
                <tr key={module.id}>
                  <th scope="row">
                    <small>{module.group}</small>
                    <br />
                    {module.label}
                  </th>
                  {shownUsers.map((user) => {
                    const current =
                      user.modules.find((entry) => entry.id === module.id)?.level ?? "NO_ACCESS";
                    const edited = changes.find(
                      (entry) => entry.userId === user.id && entry.moduleId === module.id,
                    );
                    const locked = user.role === "DIRECTOR" || !user.active;
                    return (
                      <td key={user.id} className={edited ? "permission-changed" : undefined}>
                        {locked ? (
                          <span>
                            {labels[current]} {user.role === "DIRECTOR" && "🔒"}
                          </span>
                        ) : (
                          <select
                            aria-label={`${module.label} permission for ${user.displayName}`}
                            value={edited?.level ?? current}
                            onChange={(event) => {
                              if (isPermissionLevel(event.target.value))
                                change(user.id, module.id, current, event.target.value);
                            }}
                          >
                            {(Object.keys(labels) as PermissionLevel[]).map((level) => (
                              <option key={level} value={level}>
                                {labels[level]}
                              </option>
                            ))}
                          </select>
                        )}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {matrix && !modules.length && <p>No matching modules or users.</p>}
      <div className="action-row">
        <button type="button" disabled={!changes.length || saving} onClick={save}>
          {saving ? "Saving…" : "Save changes"}
        </button>
        <button
          type="button"
          disabled={!changes.length || saving}
          onClick={() => {
            setChanges([]);
            onDirty(false);
            setMessage("");
          }}
        >
          Cancel
        </button>
        {changes.length > 0 && <span role="status">Unsaved changes</span>}
      </div>
    </section>
  );
}
