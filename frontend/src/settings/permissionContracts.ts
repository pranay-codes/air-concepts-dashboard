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
