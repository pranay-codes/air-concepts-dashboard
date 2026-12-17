import { isRecord } from "../api/client";

export type PermissionLevel = "NO_ACCESS" | "READ_ONLY" | "READ_WRITE";
export type PermissionModule = { id: string; label: string; group: string };
export type EffectiveModule = PermissionModule & { level: PermissionLevel };
export type PermissionUser = {
  id: string;
  displayName: string;
  role: string;
  active: boolean;
  modules: EffectiveModule[];
};
export type PermissionMatrix = { modules: PermissionModule[]; users: PermissionUser[] };
export type PermissionChange = {
  userId: string;
  moduleId: string;
  previous: PermissionLevel;
  level: PermissionLevel;
};
export function isPermissionLevel(value: unknown): value is PermissionLevel {
  return value === "NO_ACCESS" || value === "READ_ONLY" || value === "READ_WRITE";
}
function isModule(value: unknown): value is PermissionModule {
  return (
    isRecord(value) &&
    typeof value.id === "string" &&
    typeof value.label === "string" &&
    typeof value.group === "string"
  );
}
function isEffective(value: unknown): value is EffectiveModule {
  return isRecord(value) && isPermissionLevel(value.level) && isModule(value);
}
export function isEffectiveModules(value: unknown): value is EffectiveModule[] {
  return Array.isArray(value) && value.every(isEffective);
}
export function isPermissionMatrix(value: unknown): value is PermissionMatrix {
  return (
    isRecord(value) &&
    Array.isArray(value.modules) &&
    value.modules.every(isModule) &&
    Array.isArray(value.users) &&
    value.users.every(
      (user: unknown) =>
        isRecord(user) &&
        typeof user.id === "string" &&
        typeof user.displayName === "string" &&
        typeof user.role === "string" &&
        typeof user.active === "boolean" &&
        Array.isArray(user.modules) &&
        user.modules.every(isEffective),
    )
  );
}

export const levelOrder: PermissionLevel[] = ["READ_WRITE", "READ_ONLY", "NO_ACCESS"];
/** Text, tone and icon name for each level; text and icon carry the meaning, colour only reinforces it. */
export const levelMeta: Record<
  PermissionLevel,
  { label: string; tone: "write" | "read" | "none" }
> = {
  READ_WRITE: { label: "Read & Write", tone: "write" },
  READ_ONLY: { label: "Read Only", tone: "read" },
  NO_ACCESS: { label: "No Access", tone: "none" },
};
export const pendingKey = (userId: string, moduleId: string) => `${userId}:${moduleId}`;
/** A Director or an inactive user is never editable, so never part of a bulk change. */
export const isLocked = (user: PermissionUser) => user.role === "DIRECTOR" || !user.active;
export function currentLevel(user: PermissionUser, moduleId: string): PermissionLevel {
  return user.modules.find((entry) => entry.id === moduleId)?.level ?? "NO_ACCESS";
}
/** Modules in first-seen group order, so categories keep the server's order. */
export function groupModules<T extends { group: string }>(
  modules: T[],
): { group: string; items: T[] }[] {
  const groups: { group: string; items: T[] }[] = [];
  for (const module of modules) {
    const found = groups.find((entry) => entry.group === module.group);
    if (found) found.items.push(module);
    else groups.push({ group: module.group, items: [module] });
  }
  return groups;
}
/**
 * Bulk change for one user over the given modules. Locked users yield nothing, and only
 * permissions that actually differ are returned, each carrying the previous level the server checks.
 */
export function bulkChanges(
  user: PermissionUser,
  moduleIds: string[],
  level: PermissionLevel,
  pending: Map<string, PermissionChange>,
): PermissionChange[] {
  if (isLocked(user)) return [];
  const result: PermissionChange[] = [];
  for (const moduleId of moduleIds) {
    const previous = currentLevel(user, moduleId);
    const shown = pending.get(pendingKey(user.id, moduleId))?.level ?? previous;
    if (shown !== level) result.push({ userId: user.id, moduleId, previous, level });
  }
  return result;
}
