import { useState, type FormEvent } from "react";
import { isAccessFailure } from "../api/client";
import type { Entity } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useAction } from "../api/useAction";
import {
  HEX_COLOUR,
  PRESET_COLOURS,
  colourFromHex,
  entityColours,
} from "../scheduling/calendarColours";
import { Button } from "../ui/Action";
import { Failure } from "../ui/Feedback";
import { Modal } from "../ui/Modal";
import "./entityColour.css";

interface Props {
  api: DashboardApi;
  entity: Entity;
  entities: Entity[];
  onAccessDenied(): void;
  onClose(): void;
  onSaved(): void;
}

/** SCHED-CAL-03: choose an entity's schedule colour. Nothing changes until it is saved. */
export function EntityColourDialog({
  api,
  entity,
  entities,
  onAccessDenied,
  onClose,
  onSaved,
}: Props) {
  const saved = entity.calendarColour ?? null;
  // Null is the automatic colour.
  const [choice, setChoice] = useState<string | null>(saved);
  const automatic = entityColours(
    entities.map((item) => (item.id === entity.id ? { ...item, calendarColour: null } : item)),
  ).get(entity.id)!;
  const [hex, setHex] = useState(saved ?? automatic.solid);
  const action = useAction(`entity-colour:${entity.id}`);

  const colour = choice ? colourFromHex(choice) : automatic;
  const typed = hex.trim().replace(/^#?/, "#").toLowerCase();
  const invalid = !HEX_COLOUR.test(typed);
  const changed = choice !== saved;
  const colours = entityColours(entities);
  const sharedWith = entities.filter(
    (item) => item.id !== entity.id && colours.get(item.id)?.solid === colour.solid,
  );

  function choose(value: string) {
    setChoice(value);
    setHex(value);
  }
  function type(value: string) {
    setHex(value);
    const next = value.trim().replace(/^#?/, "#").toLowerCase();
    if (HEX_COLOUR.test(next)) setChoice(next);
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (!changed || invalid) return;
    const result = await action.run(
      (signal) => api.setEntityCalendarColour(entity.id, choice, signal),
      (error) => {
        if (isAccessFailure(error)) onAccessDenied();
      },
    );
    // Keep the choice on failure so it can be saved again.
    if (result) onSaved();
  }

  function requestClose() {
    if (action.busy) return;
    if (changed && !window.confirm("Discard the new colour for this entity?")) return;
    onClose();
  }

  const title = `Calendar colour for ${entity.displayName}`;
  return (
    <Modal title={title} onClose={requestClose} className="entity-colour-modal">
      <form onSubmit={save} aria-label={title} noValidate>
        <fieldset className="colour-presets" disabled={action.busy}>
          <legend>Preset colours</legend>
          {PRESET_COLOURS.map((preset) => (
            <label key={preset.solid} className="colour-preset">
              <input
                type="radio"
                name="entity-colour"
                checked={choice === preset.solid}
                onChange={() => choose(preset.solid)}
              />
              <span
                className="colour-chip"
                style={{ background: preset.solid }}
                aria-hidden="true"
              />
              <span>{preset.name}</span>
            </label>
          ))}
        </fieldset>
        <fieldset className="colour-custom" disabled={action.busy}>
          <legend>Custom colour</legend>
          <label>
            Colour picker
            <input
              type="color"
              value={choice ?? automatic.solid}
              onChange={(event) => choose(event.target.value.toLowerCase())}
            />
          </label>
          <label>
            Hex code
            <input
              type="text"
              value={hex}
              maxLength={7}
              spellCheck={false}
              aria-invalid={invalid}
              aria-describedby={invalid ? "entity-colour-error" : undefined}
              onChange={(event) => type(event.target.value)}
            />
          </label>
          {invalid ? (
            <p id="entity-colour-error" className="colour-error">
              Enter # followed by six letters or numbers, for example #245e9b.
            </p>
          ) : null}
        </fieldset>
        <div className="colour-preview">
          <p className="supporting">Preview on the schedule{choice ? "" : " (automatic colour)"}</p>
          <div
            className="colour-preview-card"
            style={{
              background: colour.surface,
              color: colour.ink,
              borderLeftColor: colour.solid,
            }}
          >
            <strong>Example customer</strong>
            <span>Maintenance · {entity.displayName}</span>
            <span>9:00 – 10:00 am</span>
          </div>
        </div>
        <div aria-live="polite">
          {choice && colour.solid !== choice ? (
            <p className="supporting">This colour is darkened so that text stays readable.</p>
          ) : null}
          {sharedWith.length ? (
            <p className="supporting">
              {sharedWith.map((item) => item.displayName).join(", ")} already uses this colour.
            </p>
          ) : null}
        </div>
        {action.error ? <Failure error={action.error} /> : null}
        <div className="dialog-actions">
          <Button
            variant="tertiary"
            disabled={action.busy || choice === null}
            onClick={() => {
              setChoice(null);
              setHex(automatic.solid);
            }}
          >
            Use automatic colour
          </Button>
          <Button variant="tertiary" disabled={action.busy} onClick={requestClose}>
            Cancel
          </Button>
          <Button variant="primary" type="submit" disabled={action.busy || !changed || invalid}>
            {action.busy ? "Saving…" : "Save colour"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
