import { Link, Button, recordPath } from "../ui/Action";
import { Notice } from "../ui/Feedback";
import { formatDate } from "../ui/format";
import type { WorkItem } from "./contracts";
import { InvoiceLink } from "../invoices/InvoiceLink";
import { Bar, Records, Section, type Column } from "./OverviewParts";
import type {
  Overview,
  OverviewCycleTime,
  OverviewItem,
  OverviewJob,
  OverviewPersonCount,
} from "./overviewContracts";
import {
  amounts,
  attentionItems,
  dayText,
  decisions,
  FEW_JOBS,
  owners,
  plural,
  slowestStep,
  waitingDays,
} from "./overviewModel";
import { attentionLabel, stageLabels } from "./stageText";

const stepLabels: Record<OverviewCycleTime["step"], string> = {
  QUOTE_TO_ACCEPTED: "Quote dated to accepted",
  ACCEPTED_TO_JOB_CREATED: "Accepted to vWork job created",
  QUOTE_TO_JOB_CREATED: "Quote dated to vWork job created",
};
const closeLabels: Record<string, string> = {
  PAID: "Paid",
  LOST: "Lost",
  NO_INVOICE_NEEDED: "No invoice needed",
};
const jumps = [
  ["overview-decisions", "Decisions"],
  ["overview-uninvoiced", "Money waiting"],
  ["overview-attention", "Jobs needing attention"],
  ["overview-team", "Team"],
  ["overview-pipeline", "Pipeline"],
  ["overview-performance", "Performance"],
] as const;

type Open = (item: WorkItem, section: string) => void;
type OpenJob = (job: OverviewJob) => void;

function excluded(row: OverviewCycleTime): string {
  const reasons = [
    [row.excludedBackfilled, "imported"],
    [row.excludedNoStart, "with no start date"],
    [row.excludedOutOfOrder, "out of order"],
  ] as const;
  return (
    reasons
      .filter(([count]) => count > 0)
      .map(([count, reason]) => `${count} ${reason}`)
      .join(", ") || "None"
  );
}

function Headlines({ data }: { data: Overview }) {
  const open = data.stages.reduce((total, stage) => total + stage.count, 0);
  const late = data.openItems.filter((item) => item.summary.late).length;
  const groups = [
    {
      title: "Open now",
      tiles: [
        {
          label: "Open quote work",
          value: open,
          detail: `${data.openTruncated ? "At least " : ""}${late} late`,
          target: "overview-pipeline",
        },
        {
          label: "Completed, not invoiced",
          value: data.uninvoiced.length,
          detail: data.uninvoiced.length ? "Waiting for an invoice" : "Nothing waiting",
          target: "overview-uninvoiced",
        },
        {
          label: "Invoices not sent",
          value: data.unsent.length,
          detail: data.unsent.length ? "Waiting to be sent" : "Nothing waiting",
          target: "overview-unsent",
        },
      ],
    },
    {
      title: "In the selected period",
      tiles: [
        {
          label: "Jobs completed",
          value: data.completedTotal,
          detail: `${formatDate(data.from)} to ${formatDate(data.to)}`,
          target: "overview-completed",
        },
      ],
    },
  ];
  return (
    <div className="overview-headlines">
      {groups.map((group) => (
        <Section key={group.title} title={group.title}>
          <ul className="overview-tiles">
            {group.tiles.map((tile) => (
              <li key={tile.label}>
                <Link href={`#${tile.target}`}>
                  <span className="overview-tile-label">{tile.label}</span>
                  <strong>{tile.value}</strong>
                  <span className="supporting">{tile.detail}</span>
                </Link>
              </li>
            ))}
          </ul>
        </Section>
      ))}
    </div>
  );
}

const urgency = { uninvoiced: "warning", unsent: "warning", flagged: "error", late: "error" };

function Decisions({ data }: { data: Overview }) {
  const rows = decisions(data);
  return (
    <Section id="overview-decisions" title="Needs your decision">
      {data.openTruncated ? (
        <p className="supporting">
          Flagged, late and unowned jobs are counted from the oldest 500 open jobs only.
        </p>
      ) : null}
      {rows.length ? (
        <>
          <ul className="overview-decisions">
            {rows.map((row) => (
              <li
                key={row.key}
                className={`card ${row.key === "unassigned" ? "" : `urgent-${urgency[row.key]}`}`}
              >
                <h3>{row.title}</h3>
                <p className="overview-decision-detail">{row.detail}</p>
                <p className="supporting">{row.nextStep}</p>
                <Link href={`#${row.target}`}>{row.linkLabel}</Link>
              </li>
            ))}
          </ul>
          <p className="supporting">A job can appear in more than one of these.</p>
        </>
      ) : (
        <Notice tone="success">
          Nothing needs a decision: no uninvoiced, unsent, flagged, late or unowned open jobs
          {data.openTruncated ? " were found in the jobs checked" : ""}.
        </Notice>
      )}
    </Section>
  );
}

function jobColumns(section: string, onOpen: Open): Column<OverviewItem>[] {
  return [
    {
      header: "Job",
      cell: ({ summary }) => (
        <>
          <Button
            variant="text"
            aria-label={`Open ${summary.quoteNumber}`}
            onClick={() => onOpen(summary, section)}
          >
            {summary.quoteNumber}
          </Button>
          <span className="supporting">
            {summary.jobId || "Job ID not recorded"} · {summary.entityName}
          </span>
        </>
      ),
    },
    {
      header: "Customer",
      cell: ({ summary }) => summary.customerName || "Customer not recorded",
    },
  ];
}

const stageColumn: Column<OverviewItem> = {
  header: "Stage",
  cell: ({ summary }) => (
    <>
      <span>{stageLabels[summary.stage]}</span>
      <span className="supporting">{plural(summary.daysInStage, "day")} in stage</span>
    </>
  ),
};
const ownerColumn: Column<OverviewItem> = {
  header: "Owner",
  cell: ({ summary }) => summary.owner?.displayName ?? "Unassigned",
};
const flagColumn = (header: string): Column<OverviewItem> => ({
  header,
  wide: true,
  cell: ({ summary }) => (
    <>
      {summary.late ? <span className="badge error">Late</span> : null}
      {summary.attention.map((code) => (
        <span key={code} className="supporting">
          {attentionLabel(code, summary.stage)}
        </span>
      ))}
      {!summary.late && !summary.attention.length ? "None" : null}
    </>
  ),
});

function Waiting({
  id,
  title,
  rows,
  truncated,
  generatedAt,
  showInvoice,
  onOpen,
}: {
  id: string;
  title: string;
  rows: OverviewJob[];
  truncated: boolean;
  generatedAt: string;
  showInvoice: boolean;
  onOpen: OpenJob;
}) {
  return (
    <Section id={id} title={title} note="Open now on the vWork jobs page, longest waiting first.">
      {truncated ? <Notice tone="warning">Only the first 500 are listed.</Notice> : null}
      {rows.length ? (
        <Records
          label={title}
          collapsible
          columns={[
            {
              header: "Job",
              cell: (job) => (
                <>
                  <Link
                    href={recordPath("vworkjobs", job.entityId, job.vworkJobId)}
                    aria-label={`Open vWork job ${job.reference || job.vworkJobId}`}
                    onNavigate={() => onOpen(job)}
                  >
                    {job.reference || `vWork job ${job.vworkJobId}`}
                  </Link>
                  <span className="supporting">{job.entityName}</span>
                </>
              ),
            },
            { header: "Customer", cell: (job) => job.customerName || "Customer not recorded" },
            ...(showInvoice
              ? [
                  {
                    header: "Invoice",
                    cell: (job: OverviewJob) =>
                      job.invoiceNumber ? (
                        <InvoiceLink
                          entityId={job.entityId}
                          invoiceId={job.invoiceId}
                          number={job.invoiceNumber}
                        />
                      ) : (
                        "Not recorded"
                      ),
                  },
                ]
              : []),
            {
              header: "Waiting",
              numeric: true,
              cell: (job) => dayText(waitingDays(job, generatedAt)),
            },
            { header: "Assigned to", cell: (job) => job.owner?.displayName ?? "Unassigned" },
          ]}
          rows={rows}
          rowKey={(row) => `${row.entityId}:${row.vworkJobId}`}
        />
      ) : (
        <p>Nothing is waiting here.</p>
      )}
    </Section>
  );
}

function Attention({ data, onOpen }: { data: Overview; onOpen: Open }) {
  const rows = attentionItems(data.openItems);
  return (
    <Section
      id="overview-attention"
      title="Jobs needing attention"
      note="Open jobs that are late or flagged, flagged first."
    >
      {data.openTruncated ? (
        <p className="supporting">Checked against the oldest 500 open jobs only.</p>
      ) : null}
      {rows.length ? (
        <Records
          label="Jobs needing attention"
          collapsible
          columns={[
            ...jobColumns("overview-attention", onOpen),
            stageColumn,
            ownerColumn,
            flagColumn("Why"),
          ]}
          rows={rows}
          rowKey={(row) => row.summary.id}
        />
      ) : (
        <p>No open jobs are late or flagged.</p>
      )}
    </Section>
  );
}

function Team({ data, onOpen }: { data: Overview; onOpen: Open }) {
  const groups = owners(data.openItems);
  const most = Math.max(0, ...groups.map((group) => group.items.length));
  return (
    <Section
      id="overview-team"
      title="Who has what"
      note="Open work now, by the dashboard owner. People with late or flagged jobs come first."
    >
      {data.openTruncated ? (
        <Notice tone="warning">
          Only the oldest 500 open items are listed, so counts by person are incomplete. Choose one
          entity to see more.
        </Notice>
      ) : null}
      {groups.length ? (
        groups.map((group) => (
          <details key={group.key} className="overview-person">
            <summary>
              <span className="overview-person-name">
                {group.name}: {group.items.length} open{group.late ? `, ${group.late} late` : ""}
              </span>
              {group.flagged ? (
                <span className="badge warning">{group.flagged} flagged</span>
              ) : null}
              <Bar value={group.items.length} max={most} />
            </summary>
            <Records
              label={`Open work for ${group.name}`}
              collapsible
              columns={[...jobColumns("overview-team", onOpen), stageColumn, flagColumn("Flags")]}
              rows={group.items}
              rowKey={(row) => row.summary.id}
            />
          </details>
        ))
      ) : (
        <p>No open work.</p>
      )}
    </Section>
  );
}

function Pipeline({ data }: { data: Overview }) {
  const most = Math.max(0, ...data.stages.map((row) => row.count));
  return (
    <Section
      id="overview-pipeline"
      title="Pipeline"
      note="Open work now, valued at the quote total."
    >
      <Records
        label="Open work by stage"
        table
        columns={[
          { header: "Stage", cell: (row) => stageLabels[row.stage] },
          {
            header: "Jobs",
            cell: (row) => (
              <span className="overview-measure">
                <span>{row.count}</span>
                <Bar value={row.count} max={most} />
              </span>
            ),
          },
          {
            header: "Quoted value",
            numeric: true,
            cell: (row) => (row.count ? amounts(row.totals) : "Nothing open"),
          },
        ]}
        rows={data.stages}
        rowKey={(row) => row.stage}
      />
    </Section>
  );
}

function CycleTimes({ rows }: { rows: OverviewCycleTime[] }) {
  const slowest = slowestStep(rows);
  const longest = Math.max(0, ...rows.map((row) => row.medianDays ?? 0));
  return (
    <Section
      level={3}
      title="How long each step takes"
      note="Whole days, for steps that ended in this period. Times are when the dashboard saw each change."
    >
      <Records
        label="Cycle times"
        columns={[
          {
            header: "Step",
            cell: (row) => (
              <>
                <span>{stepLabels[row.step]}</span>
                {row.step === slowest ? <span className="badge warning">Slowest step</span> : null}
                {row.sampleSize > 0 && row.sampleSize < FEW_JOBS ? (
                  <span className="badge neutral">Few jobs measured</span>
                ) : null}
              </>
            ),
          },
          {
            header: "Typical (median)",
            cell: (row) =>
              row.medianDays == null ? (
                "Not enough data"
              ) : (
                <span className="overview-measure">
                  <span>{dayText(row.medianDays)}</span>
                  <Bar value={row.medianDays} max={longest} />
                </span>
              ),
          },
          {
            header: "Average",
            numeric: true,
            cell: (row) => (row.averageDays == null ? "Not available" : dayText(row.averageDays)),
          },
          { header: "Jobs measured", numeric: true, cell: (row) => row.sampleSize },
          { header: "Left out", wide: true, cell: excluded },
        ]}
        rows={rows}
        rowKey={(row) => row.step}
      />
    </Section>
  );
}

function PeopleCounts({
  label,
  header,
  rows,
}: {
  label: string;
  header: string;
  rows: OverviewPersonCount[];
}) {
  const most = Math.max(0, ...rows.map((row) => row.count));
  return (
    <Records
      label={label}
      table
      columns={[
        { header, cell: (person) => person.name },
        {
          header: "Jobs completed",
          cell: (person) => (
            <span className="overview-measure">
              <span>{person.count}</span>
              <Bar value={person.count} max={most} />
            </span>
          ),
        },
      ]}
      rows={rows}
      rowKey={(row) => row.id ?? row.name}
    />
  );
}

function Performance({ data }: { data: Overview }) {
  return (
    <Section
      id="overview-performance"
      title="Performance in this period"
      note={`${formatDate(data.from)} to ${formatDate(data.to)}.`}
    >
      <CycleTimes rows={data.cycleTimes} />
      <Section level={3} title="Closed in this period">
        {data.closed.length ? (
          <ul className="overview-closed">
            {data.closed.map((row) => (
              <li key={row.reason} className="badge neutral">
                {closeLabels[row.reason] ?? row.reason}: {row.count}
              </li>
            ))}
          </ul>
        ) : (
          <p>Nothing closed in this period.</p>
        )}
      </Section>
      <Section
        id="overview-completed"
        level={3}
        title="Jobs completed"
        note="From the vWork jobs page. Counts do not reflect job size."
      >
        <p>{plural(data.completedTotal, "job")} completed in this period.</p>
        {data.completedTotal ? (
          <PeopleCounts
            label="Jobs completed by technician"
            header="Technician"
            rows={data.completedByTechnician}
          />
        ) : null}
      </Section>
    </Section>
  );
}

/** Reading order: headline figures, decisions, the records behind them, then performance. */
export function OverviewReport({
  data,
  onOpen,
  onOpenJob,
}: {
  data: Overview;
  onOpen: Open;
  onOpenJob: OpenJob;
}) {
  return (
    <>
      <nav className="overview-jumps" aria-label="On this page">
        <span className="supporting">On this page</span>
        {jumps.map(([target, label]) => (
          <Link key={target} href={`#${target}`}>
            {label}
          </Link>
        ))}
      </nav>
      <Headlines data={data} />
      <Decisions data={data} />
      <Waiting
        id="overview-uninvoiced"
        title="Completed, not invoiced"
        rows={data.uninvoiced}
        truncated={data.uninvoicedTruncated}
        generatedAt={data.generatedAt}
        showInvoice={false}
        onOpen={onOpenJob}
      />
      <Waiting
        id="overview-unsent"
        title="Invoices created, not sent"
        rows={data.unsent}
        truncated={data.unsentTruncated}
        generatedAt={data.generatedAt}
        showInvoice
        onOpen={onOpenJob}
      />
      <Attention data={data} onOpen={onOpen} />
      <Team data={data} onOpen={onOpen} />
      <Pipeline data={data} />
      <Performance data={data} />
    </>
  );
}
