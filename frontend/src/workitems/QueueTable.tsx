import { Button, Link, recordPath } from "../ui/Action";
import type { QueueRow, Target } from "./queueModel";
import "./queue.css";

export type OpenTarget = (target: Target) => void;

const pages = { request: "requests", schedule: "scheduling", vworkjob: "vworkjobs" } as const;

/** A link to another screen, or a button for the quote detail that opens within My Work. */
function Go({
  target,
  open,
  className,
  id,
  label,
  children,
}: {
  target: Target;
  open: OpenTarget;
  className: string;
  id?: string;
  label: string;
  children: string;
}) {
  return target.type === "quote" ? (
    <Button id={id} className={className} aria-label={label} onClick={() => open(target)}>
      {children}
    </Button>
  ) : (
    <Link
      id={id}
      className={className}
      aria-label={label}
      href={recordPath(pages[target.type], target.entityId, target.id)}
      onNavigate={() => open(target)}
    >
      {children}
    </Link>
  );
}

function References({
  row,
  open,
  canOpenRequest,
}: {
  row: QueueRow;
  open: OpenTarget;
  canOpenRequest: boolean;
}) {
  const request = row.request;
  return (
    <div className="queue-refs">
      {row.reference ? (
        <Go
          target={row.reference.target}
          open={open}
          className={row.reference.target.type === "quote" ? "row-title" : "queue-ref"}
          label={`Open ${row.reference.label}`}
        >
          {row.reference.label}
        </Go>
      ) : null}
      {request && canOpenRequest ? (
        <Go
          target={{ type: "request", entityId: row.entityId, id: request.id }}
          open={open}
          className="queue-ref"
          label={`Open service request ${request.label}`}
        >
          {request.label}
        </Go>
      ) : request ? (
        <span>{request.label}</span>
      ) : null}
      {row.related.map((link) => (
        <Link key={link.href} href={link.href} target="_blank" rel="noopener noreferrer">
          {link.label}
        </Link>
      ))}
      {!row.reference && !row.request && !row.related.length ? <span>No reference</span> : null}
      {row.details.map((detail) => (
        <span className="supporting" key={detail}>
          {detail}
        </span>
      ))}
    </div>
  );
}

function Badges({ row }: { row: QueueRow }) {
  return (
    <div className="queue-badges">
      {row.badges.map((badge) => (
        <span className={`badge ${badge.tone}`} key={badge.label}>
          {badge.label}
        </span>
      ))}
    </div>
  );
}

function Problems({ row }: { row: QueueRow }) {
  return row.problems.map((problem) => (
    <p key={problem} className={row.blocked || row.overdue ? "queue-problem" : "supporting"}>
      {problem}
    </p>
  ));
}

const rowClass = (row: QueueRow) =>
  row.blocked || row.overdue ? "urgent" : row.today ? "due" : undefined;

/** Rows on desktop, stacked work items on narrow screens. */
export function QueueTable({
  rows,
  label,
  caption,
  compact,
  narrow,
  canOpenRequest,
  open,
}: {
  rows: QueueRow[];
  label: string;
  caption: string;
  compact: boolean;
  /** Too narrow for every column: related facts share a cell so the next action stays in view. */
  narrow: boolean;
  canOpenRequest: boolean;
  open: OpenTarget;
}) {
  const action = (row: QueueRow) => (
    <Go
      target={row.action.target}
      open={open}
      className="queue-action"
      id={row.action.id}
      label={row.action.ariaLabel}
    >
      {row.action.label}
    </Go>
  );
  if (compact)
    return (
      <ul className="queue-cards" aria-label={label}>
        {rows.map((row) => (
          <li key={row.key}>
            <article className={["card queue-card", rowClass(row)].filter(Boolean).join(" ")}>
              <h3>{row.title}</h3>
              <Badges row={row} />
              <p>
                <strong>{row.customer}</strong>
                <span className="supporting">
                  {row.entityName} · {row.when.label}: {row.when.value}
                </span>
              </p>
              <Problems row={row} />
              <References row={row} open={open} canOpenRequest={canOpenRequest} />
              {action(row)}
            </article>
          </li>
        ))}
      </ul>
    );
  return (
    <div className="data-grid-scroll" role="region" aria-label={label} tabIndex={0}>
      <table className="data-grid queue-grid">
        <caption className="visually-hidden">{caption}</caption>
        <thead>
          <tr>
            <th scope="col">Action required</th>
            <th scope="col">Customer</th>
            <th scope="col">Reference</th>
            {narrow ? null : <th scope="col">Entity</th>}
            <th scope="col">{narrow ? "Date and status" : "Date"}</th>
            {narrow ? null : <th scope="col">Status</th>}
            {narrow ? null : <th scope="col">Next action</th>}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.key} className={rowClass(row)}>
              <th scope="row">
                <strong>{row.title}</strong>
                <Problems row={row} />
                {narrow ? <div className="queue-inline-action">{action(row)}</div> : null}
              </th>
              <td className="wrap">
                {row.customer}
                {narrow ? <span className="supporting">{row.entityName}</span> : null}
              </td>
              <td className="wrap">
                <References row={row} open={open} canOpenRequest={canOpenRequest} />
              </td>
              {narrow ? null : <td>{row.entityName}</td>}
              <td className={narrow ? "wrap" : undefined}>
                <span className="supporting">{row.when.label}</span>
                {row.when.value}
                {narrow ? <Badges row={row} /> : null}
              </td>
              {narrow ? null : (
                <td className="badges">
                  <Badges row={row} />
                </td>
              )}
              {narrow ? null : <td>{action(row)}</td>}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
