import { useState } from "react";
import { Modal } from "../ui/Modal";
import {
  levelMeta,
  levelOrder,
  type PermissionChange,
  type PermissionLevel,
} from "./permissionContracts";

export type BulkRequest = {
  title: string;
  scope: string;
  level: PermissionLevel;
  changes: PermissionChange[];
  from: Record<string, PermissionLevel>;
};

/** "Set all" or "Set category" control: pick a level, then confirm the affected permissions. */
export function BulkSetter({
  label,
  onPick,
}: {
  label: string;
  onPick(level: PermissionLevel): void;
}) {
  return (
    <select
      className="perm-bulk"
      aria-label={label}
      value=""
      onChange={(event) => {
        const value = levelOrder.find((level) => level === event.target.value);
        if (value) onPick(value);
      }}
    >
      <option value="">{label.startsWith("Set all") ? "Set all…" : "Set…"}</option>
      {levelOrder.map((level) => (
        <option key={level} value={level}>
          {levelMeta[level].label}
        </option>
      ))}
    </select>
  );
}

export function BulkConfirm({
  request,
  moduleLabels,
  onConfirm,
  onCancel,
}: {
  request: BulkRequest;
  moduleLabels: Map<string, string>;
  onConfirm(): void;
  onCancel(): void;
}) {
  const [busy, setBusy] = useState(false);
  const count = request.changes.length;
  return (
    <Modal title={request.title} onClose={onCancel} describedBy="bulk-confirm-body">
      <div id="bulk-confirm-body">
        {count === 0 ? (
          <p>
            Nothing to change: {request.scope} already has {levelMeta[request.level].label}.
          </p>
        ) : (
          <>
            <p>
              Set <strong>{count}</strong> permission{count === 1 ? "" : "s"} for {request.scope} to{" "}
              <strong>{levelMeta[request.level].label}</strong>. Changes are not saved until you
              choose Save changes. Director permissions are never changed.
            </p>
            <ul className="perm-affected">
              {request.changes.slice(0, 12).map((change) => (
                <li key={change.moduleId}>
                  {moduleLabels.get(change.moduleId) ?? change.moduleId}:{" "}
                  {levelMeta[request.from[change.moduleId] ?? change.previous].label} →{" "}
                  {levelMeta[change.level].label}
                </li>
              ))}
              {count > 12 && <li>and {count - 12} more</li>}
            </ul>
          </>
        )}
        <div className="action-row">
          <button
            type="button"
            disabled={count === 0 || busy}
            data-autofocus
            onClick={() => {
              setBusy(true);
              onConfirm();
            }}
          >
            Apply to {count} permission{count === 1 ? "" : "s"}
          </button>
          <button type="button" onClick={onCancel}>
            Cancel
          </button>
        </div>
      </div>
    </Modal>
  );
}
