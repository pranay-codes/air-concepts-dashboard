import { useCallback, useEffect, useMemo, useState } from "react";
import { ApiError } from "../api/client";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Failure, Loading } from "../ui/Feedback";
import { useMediaQuery } from "../ui/useMediaQuery";
import { BulkConfirm, type BulkRequest } from "./PermissionBulk";
import { MatrixView, UserView } from "./PermissionViews";
import {
  bulkChanges,
  groupModules,
  pendingKey,
  type PermissionChange,
  type PermissionLevel,
  type PermissionUser,
} from "./permissionContracts";
import "./permissions.css";

type Props = { api: DashboardApi; onDirty(value: boolean): void };
type Toast = { tone: "success" | "error"; text: string } | null;
const roleOptions = ["DIRECTOR", "FINANCIAL_ADMIN", "STANDARD_USER"];

export function PermissionSettings({ api, onDirty }: Props) {
  const load = useCallback((signal: AbortSignal) => api.permissions(signal), [api]);
  const resource = useResource("permissions", load);
  const matrix = resource.data;
  const mobile = useMediaQuery("(max-width: 640px)");
  const [pending, setPending] = useState<Map<string, PermissionChange>>(new Map());
  const [viewChoice, setViewChoice] = useState<"matrix" | "user" | null>(null);
  const [search, setSearch] = useState("");
  const [userFilter, setUserFilter] = useState("");
  const [roleFilter, setRoleFilter] = useState("");
  const [category, setCategory] = useState("");
  const [selectedId, setSelectedId] = useState("");
  const [saving, setSaving] = useState(false);
  const [toast, setToast] = useState<Toast>(null);
  const [bulk, setBulk] = useState<BulkRequest | null>(null);
  const view = viewChoice ?? (mobile ? "user" : "matrix");
  const count = pending.size;

  useEffect(() => {
    if (toast?.tone !== "success") return;
    const timer = window.setTimeout(() => setToast(null), 4000);
    return () => window.clearTimeout(timer);
  }, [toast]);

  function apply(next: Map<string, PermissionChange>) {
    setPending(next);
    onDirty(next.size > 0);
    setToast(null);
  }
  function merge(changes: PermissionChange[]) {
    const next = new Map(pending);
    for (const change of changes) {
      const key = pendingKey(change.userId, change.moduleId);
      if (change.level === change.previous) next.delete(key);
      else next.set(key, change);
    }
    apply(next);
  }
  function set(user: PermissionUser, moduleId: string, level: PermissionLevel) {
    const previous = user.modules.find((entry) => entry.id === moduleId)?.level ?? "NO_ACCESS";
    merge([{ userId: user.id, moduleId, previous, level }]);
  }
  function startBulk(
    user: PermissionUser,
    group: string | null,
    ids: string[],
    level: PermissionLevel,
  ) {
    const changes = bulkChanges(user, ids, level, pending);
    setBulk({
      title: group ? `Set ${group} permissions` : "Set all permissions",
      scope: group ? `${user.displayName}'s ${group} modules` : user.displayName,
      level,
      changes,
      from: Object.fromEntries(
        changes.map((c) => [
          c.moduleId,
          pending.get(pendingKey(c.userId, c.moduleId))?.level ?? c.previous,
        ]),
      ),
    });
  }
  async function save() {
    setSaving(true);
    try {
      await api.savePermissions([...pending.values()]);
      setPending(new Map());
      onDirty(false);
      resource.refresh();
      setToast({ tone: "success", text: "Permissions saved." });
    } catch (error) {
      setToast({
        tone: "error",
        text:
          error instanceof ApiError && error.status === 409
            ? "Permissions changed elsewhere. Discard your changes and refresh, then try again."
            : "Permissions could not be saved. Your changes are kept; try again.",
      });
    } finally {
      setSaving(false);
    }
  }

  const term = search.trim().toLowerCase();
  const view$ = useMemo(() => {
    if (!matrix) return { users: [], modules: [] };
    const allowed = matrix.users.filter(
      (user) =>
        (!userFilter || user.id === userFilter) && (!roleFilter || user.role === roleFilter),
    );
    const inCategory = matrix.modules.filter((m) => !category || m.group === category);
    if (!term) return { users: allowed, modules: inCategory };
    const moduleHits = inCategory.filter(
      (m) => m.label.toLowerCase().includes(term) || m.group.toLowerCase().includes(term),
    );
    const userHits = allowed.filter((u) => u.displayName.toLowerCase().includes(term));
    if (!moduleHits.length && !userHits.length) return { users: [], modules: [] };
    return {
      users: userHits.length ? userHits : allowed,
      modules: moduleHits.length ? moduleHits : inCategory,
    };
  }, [matrix, term, userFilter, roleFilter, category]);
  const filtered = !!(search || userFilter || roleFilter || category);
  const moduleLabels = new Map(matrix?.modules.map((m) => [m.id, m.label]) ?? []);
  const shown = { ...view$, pending, disabled: saving, onSet: set, onBulk: startBulk };

  return (
    <section aria-labelledby="permissions-title" className="permissions">
      <h2 id="permissions-title">Permissions</h2>
      <p className="perm-intro">
        Directors always have full access. Changes apply to each user across entities.
      </p>
      <div className="permissions-toolbar" role="search" aria-label="Filter permissions">
        <input
          type="search"
          aria-label="Search users or modules"
          placeholder="Search users or modules"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
        <select
          aria-label="Filter by user"
          value={userFilter}
          onChange={(e) => setUserFilter(e.target.value)}
        >
          <option value="">All users</option>
          {matrix?.users.map((user) => (
            <option key={user.id} value={user.id}>
              {user.displayName}
            </option>
          ))}
        </select>
        <select
          aria-label="Filter by role"
          value={roleFilter}
          onChange={(e) => setRoleFilter(e.target.value)}
        >
          <option value="">All roles</option>
          {roleOptions.map((role) => (
            <option key={role} value={role}>
              {role
                .replace("_", " ")
                .toLowerCase()
                .replace(/(^|\s)\w/g, (c) => c.toUpperCase())}
            </option>
          ))}
        </select>
        <select
          aria-label="Filter by category"
          value={category}
          onChange={(e) => setCategory(e.target.value)}
        >
          <option value="">All categories</option>
          {groupModules(matrix?.modules ?? []).map(({ group }) => (
            <option key={group} value={group}>
              {group}
            </option>
          ))}
        </select>
        <button
          type="button"
          className="perm-clear"
          disabled={!filtered}
          onClick={() => {
            setSearch("");
            setUserFilter("");
            setRoleFilter("");
            setCategory("");
          }}
        >
          Clear filters
        </button>
        <div className="perm-views" role="group" aria-label="View">
          {(["matrix", "user"] as const).map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={view === value}
              onClick={() => setViewChoice(value)}
            >
              {value === "matrix" ? "Matrix view" : "By user view"}
            </button>
          ))}
        </div>
      </div>
      {toast && (
        <div
          className={`perm-toast ${toast.tone}`}
          role={toast.tone === "error" ? "alert" : "status"}
        >
          <span>{toast.text}</span>
          <button type="button" aria-label="Dismiss message" onClick={() => setToast(null)}>
            ×
          </button>
        </div>
      )}
      {resource.status === "loading" && <Loading label="Loading permissions…" />}
      {resource.status === "error" && <Failure error={resource.error} onRetry={resource.refresh} />}
      {matrix && view$.users.length > 0 && view$.modules.length > 0 ? (
        view === "matrix" ? (
          <MatrixView {...shown} />
        ) : (
          <UserView {...shown} selectedId={selectedId} onSelect={setSelectedId} />
        )
      ) : (
        matrix && (
          <p className="perm-empty">
            No matching modules or users. <span>Use Clear filters to see everyone.</span>
          </p>
        )
      )}
      {count > 0 && (
        <div className="perm-savebar" role="region" aria-label="Unsaved permission changes">
          <span role="status">
            {count} unsaved change{count === 1 ? "" : "s"}
          </span>
          <button type="button" disabled={saving} onClick={() => apply(new Map())}>
            Discard
          </button>
          <button type="button" className="primary" disabled={saving} onClick={save}>
            {saving ? "Saving…" : "Save changes"}
          </button>
        </div>
      )}
      {bulk && (
        <BulkConfirm
          request={bulk}
          moduleLabels={moduleLabels}
          onCancel={() => setBulk(null)}
          onConfirm={() => {
            merge(bulk.changes);
            setBulk(null);
          }}
        />
      )}
    </section>
  );
}
