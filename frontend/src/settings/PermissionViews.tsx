import { LockedBadge, PermissionBadge } from "./PermissionBadge";
import { BulkSetter } from "./PermissionBulk";
import {
  currentLevel,
  isLocked,
  pendingKey,
  type PermissionChange,
  type PermissionLevel,
  type PermissionModule,
  type PermissionUser,
} from "./permissionContracts";

export type ViewProps = {
  users: PermissionUser[];
  modules: PermissionModule[];
  pending: Map<string, PermissionChange>;
  disabled: boolean;
  onSet(user: PermissionUser, moduleId: string, level: PermissionLevel): void;
  onBulk(user: PermissionUser, moduleIds: string[], level: PermissionLevel): void;
};
const roleText = (role: string) =>
  role
    .toLowerCase()
    .split("_")
    .map((word) => word[0]?.toUpperCase() + word.slice(1))
    .join(" ");

function Cell({
  user,
  module,
  props,
}: {
  user: PermissionUser;
  module: PermissionModule;
  props: ViewProps;
}) {
  const saved = currentLevel(user, module.id);
  const level = props.pending.get(pendingKey(user.id, module.id))?.level ?? saved;
  if (isLocked(user)) return <LockedBadge level={level} director={user.role === "DIRECTOR"} />;
  return (
    <PermissionBadge
      level={level}
      saved={saved}
      disabled={props.disabled}
      name={`${module.label} permission for ${user.displayName}`}
      onChange={(next) => props.onSet(user, module.id, next)}
    />
  );
}

export function MatrixView(props: ViewProps) {
  return (
    <div className="permissions-scroll" role="region" aria-label="Permission matrix" tabIndex={0}>
      <table className="permissions-table">
        <caption className="visually-hidden">Permissions by module and user</caption>
        <thead>
          <tr>
            <th scope="col">Module</th>
            {props.users.map((user) => (
              <th scope="col" key={user.id}>
                <span className="perm-user">{user.displayName}</span>
                <span className="perm-role">
                  {roleText(user.role)}
                  {!user.active && " · Inactive"}
                </span>
                {!isLocked(user) && (
                  <BulkSetter
                    label={`Set all permissions for ${user.displayName}`}
                    onPick={(level) =>
                      props.onBulk(
                        user,
                        props.modules.map((m) => m.id),
                        level,
                      )
                    }
                  />
                )}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {props.modules.map((module) => (
            <tr key={module.id}>
              <th scope="row">{module.label}</th>
              {props.users.map((user) => (
                <td key={user.id}>
                  <Cell user={user} module={module} props={props} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function UserView({
  selectedId,
  onSelect,
  ...props
}: ViewProps & { selectedId: string; onSelect(id: string): void }) {
  const user =
    props.users.find((entry) => entry.id === selectedId) ??
    props.users.find((entry) => !isLocked(entry)) ??
    props.users[0];
  if (!user) return null;
  return (
    <div className="perm-user-view">
      <div className="perm-user-head">
        <label>
          User
          <select value={user.id} onChange={(event) => onSelect(event.target.value)}>
            {props.users.map((entry) => (
              <option key={entry.id} value={entry.id}>
                {entry.displayName}
              </option>
            ))}
          </select>
        </label>
        <p>
          <strong>{user.displayName}</strong>
          <span className="perm-role">
            {roleText(user.role)}
            {!user.active && " · Inactive"}
          </span>
        </p>
        {!isLocked(user) && (
          <BulkSetter
            label={`Set all permissions for ${user.displayName}`}
            onPick={(level) =>
              props.onBulk(
                user,
                props.modules.map((m) => m.id),
                level,
              )
            }
          />
        )}
      </div>
      <ul className="perm-list" aria-label="Module permissions">
        {props.modules.map((module) => (
          <li key={module.id}>
            <span>{module.label}</span>
            <Cell user={user} module={module} props={props} />
          </li>
        ))}
      </ul>
    </div>
  );
}
