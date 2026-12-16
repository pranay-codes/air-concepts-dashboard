import {
  memo,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type DragEvent,
  type KeyboardEvent,
  type PointerEvent,
} from "react";
import { businessDate, dateLabel, localInput, timeLabel, weekdayIndex } from "../calendarModel";
import {
  HOUR_PX,
  columnHours,
  dayBounds,
  initialScrollMinutes,
  instantAtMinutes,
  layoutColumn,
  minutesInColumn,
  segmentsOn,
  type GridScale,
} from "../calendarLayout";
import type { ScheduleEntry } from "../contracts";
import { EventCard } from "./EventCard";
import type { CalendarActions, CalendarPerson, CardContext } from "./types";

export type GridColumn = {
  key: string;
  date: string;
  /** Team view: the employee this column belongs to. */
  employee?: CalendarPerson;
  entries: ScheduleEntry[];
};

const SLOT_MINUTES = 30;
const SLOT_PX = (SLOT_MINUTES / 60) * HOUR_PX;

function offsetLabel(instant: string) {
  return (
    new Intl.DateTimeFormat("en-NZ", { timeZone: "Pacific/Auckland", timeZoneName: "shortOffset" })
      .formatToParts(new Date(instant))
      .find((part) => part.type === "timeZoneName")?.value ?? ""
  );
}
const hourText = (hour: number) =>
  `${hour % 12 === 0 ? 12 : hour % 12} ${hour < 12 || hour === 24 ? "am" : "pm"}`;

/** The current instant, refreshed every minute for the current-time line. */
function useNow() {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 60000);
    return () => window.clearInterval(timer);
  }, []);
  return now;
}

/**
 * SCHED-CAL-05: a time grid with a sticky date/employee header and a sticky hour gutter. Day, Work week and
 * Week draw one combined column per date; Team draws one column per employee for a single date.
 */
export function TimeGrid({
  label,
  columns,
  scale,
  maxLanes,
  workStartHour,
  workEndHour,
  ctx,
  actions,
  allowDrag,
  minColumn,
}: {
  label: string;
  columns: GridColumn[];
  scale: GridScale;
  maxLanes: number;
  workStartHour: number;
  workEndHour: number;
  ctx: CardContext;
  actions: CalendarActions;
  /** False for touch, so scrolling can never change a schedule. */
  allowDrag: boolean;
  minColumn: string;
}) {
  const scroller = useRef<HTMLDivElement>(null);
  const now = useNow();
  const today = businessDate();
  const firstDate = columns[0]?.date ?? today;
  const hours = useMemo(() => columnHours(firstDate, scale), [firstDate, scale]);
  const dstDay = hours.length !== 24;
  const showsToday = columns.some((column) => column.date === today);
  const scrollKey = `${scale}:${columns.map((column) => column.date).join(",")}`;
  // Scroll once per date range or view: refreshes, previews and forms keep the user's position.
  useLayoutEffect(() => {
    if (!scroller.current) return;
    const nowMinutes = minutesInColumn(today, Date.now(), scale);
    scroller.current.scrollTop =
      (initialScrollMinutes(workStartHour, showsToday, nowMinutes) / 60) * HOUR_PX;
    // eslint-disable-next-line react-hooks/exhaustive-deps -- deliberately only when the range changes
  }, [scrollKey]);
  const allDay = columns.map((column) =>
    segmentsOn(column.entries, column.date, scale).filter((segment) => segment.allDay),
  );
  const hasAllDay = allDay.some((list) => list.length);
  const template = `var(--cal-gutter) repeat(${columns.length}, minmax(${minColumn}, 1fr))`;
  return (
    <div
      ref={scroller}
      className="cal-scroll"
      role="region"
      aria-label={label}
      tabIndex={-1}
      style={{ "--cal-hour": `${HOUR_PX}px` } as React.CSSProperties}
    >
      <div
        className={`cal-grid${columns.length === 1 && !columns[0]!.employee ? " is-day" : ""}`}
        style={{ gridTemplateColumns: template }}
      >
        <div className="cal-corner" aria-hidden="true">
          {dstDay ? "DST" : ""}
        </div>
        {columns.map((column) => (
          <div
            key={column.key}
            className={`cal-head${column.date === today && !column.employee ? " is-today" : ""}`}
          >
            {column.employee ? (
              <span className="cal-head-person">
                <span
                  className="cal-initials"
                  style={{ background: column.employee.colour.solid }}
                  aria-hidden="true"
                >
                  {column.employee.initials}
                </span>
                <span className="cal-head-name">
                  {column.employee.name}
                  {!column.employee.active ? " (Inactive)" : ""}
                </span>
              </span>
            ) : (
              <button
                type="button"
                className="cal-head-date"
                onClick={() => actions.onDay(column.date)}
                aria-label={`View day ${dateLabel(column.date)}`}
                aria-current={column.date === today ? "date" : undefined}
              >
                <span className="cal-head-weekday">
                  {new Intl.DateTimeFormat("en-NZ", { weekday: "short", timeZone: "UTC" }).format(
                    new Date(`${column.date}T12:00Z`),
                  )}
                </span>
                <span className="cal-head-day">{Number(column.date.slice(-2))}</span>
              </button>
            )}
          </div>
        ))}
        {hasAllDay ? (
          <>
            <div className="cal-allday-label">All day</div>
            {columns.map((column, index) => (
              <div key={column.key} className="cal-allday">
                {allDay[index]!.map((segment) => (
                  <EventCard
                    key={segment.entry.id}
                    entry={segment.entry}
                    ctx={ctx}
                    variant="allday"
                    column={column.employee?.id}
                    onOpen={actions.onOpen}
                  />
                ))}
              </div>
            ))}
          </>
        ) : null}
        <div className="cal-gutter" aria-hidden="true">
          {hours.map((hour, index) => {
            const localHour = scale === "wall" ? index : Number(localInput(hour).slice(11, 13));
            return (
              <div key={hour} className="cal-gutter-hour">
                {index === 0 ? null : (
                  <span>
                    {hourText(localHour)}
                    {dstDay ? <small>{offsetLabel(hour)}</small> : null}
                  </span>
                )}
              </div>
            );
          })}
        </div>
        {columns.map((column, index) => (
          <Column
            key={column.key}
            column={column}
            index={index}
            scale={scale}
            hours={hours.length}
            dstDay={dstDay}
            maxLanes={maxLanes}
            workStartHour={workStartHour}
            workEndHour={workEndHour}
            ctx={ctx}
            actions={actions}
            allowDrag={allowDrag}
            nowTop={
              column.date === today
                ? (minutesInColumn(today, now, scale) / 60) * HOUR_PX
                : undefined
            }
          />
        ))}
      </div>
    </div>
  );
}

const Column = memo(function Column({
  column,
  index,
  scale,
  hours,
  dstDay,
  maxLanes,
  workStartHour,
  workEndHour,
  ctx,
  actions,
  allowDrag,
  nowTop,
}: {
  column: GridColumn;
  index: number;
  scale: GridScale;
  hours: number;
  dstDay: boolean;
  maxLanes: number;
  workStartHour: number;
  workEndHour: number;
  ctx: CardContext;
  actions: CalendarActions;
  allowDrag: boolean;
  nowTop?: number;
}) {
  const { date, employee } = column;
  const body = useRef<HTMLDivElement>(null);
  const [focusIndex, setFocusIndex] = useState(workStartHour * 2);
  const [selecting, setSelecting] = useState<{ from: number; to: number } | null>(null);
  const suppressClick = useRef(false);
  const layout = useMemo(
    () => layoutColumn(segmentsOn(column.entries, date, scale), maxLanes),
    [column.entries, date, scale, maxLanes],
  );
  const slots = useMemo(
    () =>
      Array.from({ length: hours * 2 }, (_, i) => {
        const instant = instantAtMinutes(date, i * SLOT_MINUTES, scale);
        const localHour =
          scale === "wall"
            ? Math.floor(i / 2)
            : instant
              ? Number(localInput(instant).slice(11, 13))
              : -1;
        return { instant, offHours: localHour < workStartHour || localHour >= workEndHour };
      }),
    [date, scale, hours, workStartHour, workEndHour],
  );
  const weekend = [0, 6].includes(weekdayIndex(date));
  const dayStart = dayBounds(date).start;
  const minutesAt = (clientY: number) =>
    Math.max(0, clientY - (body.current?.getBoundingClientRect().top ?? 0)) / (HOUR_PX / 60);
  const slotAt = (clientY: number) =>
    Math.max(0, Math.min(slots.length - 1, Math.floor(minutesAt(clientY) / SLOT_MINUTES)));
  function pointerInstant(event: DragEvent<HTMLElement>): string | null {
    const minutes = minutesAt(event.clientY);
    if (scale === "instant") return new Date(dayStart + Math.floor(minutes) * 60000).toISOString();
    const snapped = instantAtMinutes(date, Math.floor(minutes), scale);
    if (!snapped) return null;
    return new Date(Date.parse(snapped) + (Math.floor(minutes) % 15) * 60000).toISOString();
  }
  function keyDown(event: KeyboardEvent<HTMLButtonElement>, slot: number) {
    const keys = ["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "Home", "End"];
    if (!keys.includes(event.key)) return;
    event.preventDefault();
    const grid = event.currentTarget.closest(".cal-grid");
    let targetColumn = index;
    let next = slot;
    if (event.key === "ArrowUp") next = Math.max(0, slot - 1);
    if (event.key === "ArrowDown") next = Math.min(slots.length - 1, slot + 1);
    if (event.key === "Home") next = 0;
    if (event.key === "End") next = slots.length - 1;
    if (event.key === "ArrowLeft") targetColumn = index - 1;
    if (event.key === "ArrowRight") targetColumn = index + 1;
    const target = grid
      ?.querySelectorAll<HTMLElement>(".cal-column")
      [targetColumn]?.querySelectorAll<HTMLButtonElement>(".schedule-slot:not([disabled])");
    if (!target?.length) return;
    if (targetColumn === index) setFocusIndex(next);
    target[Math.min(next, target.length - 1)]?.focus();
  }
  function pointerDown(event: PointerEvent<HTMLDivElement>) {
    if (!allowDrag || event.pointerType !== "mouse" || event.button !== 0) return;
    if (!(event.target as HTMLElement).classList.contains("schedule-slot")) return;
    const slot = slotAt(event.clientY);
    setSelecting({ from: slot, to: slot });
  }
  function pointerMove(event: PointerEvent<HTMLDivElement>) {
    if (!selecting) return;
    const slot = slotAt(event.clientY);
    if (slot !== selecting.to) setSelecting({ ...selecting, to: slot });
  }
  function pointerUp() {
    if (!selecting) return;
    const from = Math.min(selecting.from, selecting.to);
    const to = Math.max(selecting.from, selecting.to);
    setSelecting(null);
    if (from === to) return;
    const start = slots[from]?.instant;
    const end = slots[to + 1]?.instant ?? instantAtMinutes(date, (to + 1) * SLOT_MINUTES, scale);
    if (!start || !end) return;
    suppressClick.current = true;
    actions.onCreate(date, employee?.id, start, end);
  }
  return (
    <div
      className={`cal-column schedule-day-column${nowTop !== undefined ? " is-today" : ""}${weekend ? " is-weekend" : ""}`}
      role="group"
      aria-label={`${employee ? `${employee.name}, ` : ""}${dateLabel(date)}`}
    >
      <div
        ref={body}
        className="cal-column-body"
        style={{ height: hours * HOUR_PX }}
        onDragOver={(event) => {
          event.preventDefault();
          event.currentTarget.classList.add("drag-over");
        }}
        onDragLeave={(event) => {
          if (!(
            event.relatedTarget instanceof Node && event.currentTarget.contains(event.relatedTarget)
          ))
            event.currentTarget.classList.remove("drag-over");
        }}
        onDrop={(event) => {
          event.stopPropagation();
          event.currentTarget.classList.remove("drag-over");
          actions.onDrop(event, date, employee?.id, pointerInstant(event));
        }}
        onPointerDown={pointerDown}
        onPointerMove={pointerMove}
        onPointerUp={pointerUp}
        onPointerCancel={() => setSelecting(null)}
      >
        {slots.map((slot, i) =>
          slot.instant ? (
            <button
              key={i}
              type="button"
              className={`schedule-slot cal-slot${i % 2 ? " is-half" : ""}${slot.offHours ? " is-off-hours" : ""}`}
              style={{ height: SLOT_PX }}
              tabIndex={i === Math.min(focusIndex, slots.length - 1) ? 0 : -1}
              aria-label={`Add schedule ${employee?.name ?? "on"} ${dateLabel(date)} ${timeLabel(slot.instant)}${dstDay ? ` ${offsetLabel(slot.instant)}` : ""}`}
              onFocus={() => setFocusIndex(i)}
              onKeyDown={(event) => keyDown(event, i)}
              onClick={() => {
                if (suppressClick.current) {
                  suppressClick.current = false;
                  return;
                }
                actions.onCreate(date, employee?.id, slot.instant!);
              }}
            />
          ) : (
            <div
              key={i}
              className="cal-slot is-missing"
              style={{ height: SLOT_PX }}
              aria-hidden="true"
            />
          ),
        )}
        {selecting ? (
          <div
            className="cal-selection"
            aria-hidden="true"
            style={{
              top: Math.min(selecting.from, selecting.to) * SLOT_PX,
              height: (Math.abs(selecting.to - selecting.from) + 1) * SLOT_PX,
            }}
          >
            {(() => {
              const from = slots[Math.min(selecting.from, selecting.to)]?.instant;
              const to = slots[Math.max(selecting.from, selecting.to) + 1]?.instant;
              return from ? `${timeLabel(from)}${to ? `–${timeLabel(to)}` : ""}` : "";
            })()}
          </div>
        ) : null}
        {layout.placed.map((row) => (
          <div
            key={row.entry.id}
            className="cal-placed schedule-day-event"
            style={{
              top: row.top,
              height: row.height,
              left: `calc(${(row.lane * 100) / row.lanes}% + 1px)`,
              width: `calc(${100 / row.lanes}% - 3px)`,
            }}
          >
            <EventCard
              entry={row.entry}
              ctx={ctx}
              variant="timed"
              column={employee?.id}
              height={row.height}
              segmentOffsetMs={Math.max(
                0,
                (row.continuesBefore ? dayStart : Date.parse(row.entry.startsAt)) -
                  Date.parse(row.entry.startsAt),
              )}
              onOpen={actions.onOpen}
              resizable={allowDrag && !row.continuesAfter}
            />
          </div>
        ))}
        {layout.overflow.map((group) => (
          <button
            key={`more-${group.top}`}
            type="button"
            className="cal-more"
            style={{
              top: group.top,
              left: `calc(${(group.lane * 100) / group.lanes}% + 1px)`,
              width: `calc(${100 / group.lanes}% - 3px)`,
            }}
            aria-label={`Show ${group.entries.length} more overlapping commitments`}
            onClick={(event) => actions.onOverflow(group.entries, event.currentTarget)}
          >
            +{group.entries.length}
          </button>
        ))}
        {nowTop !== undefined ? (
          <div className="cal-now" style={{ top: nowTop }} aria-hidden="true" />
        ) : null}
      </div>
    </div>
  );
});
