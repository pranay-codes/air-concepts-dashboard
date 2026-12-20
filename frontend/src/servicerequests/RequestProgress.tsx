import type { CloseReason, RequestStatus } from "./contracts";

type Stage = "Assess" | "Quote" | "Job" | "Invoice" | "Paid" | "Closed";
const stages: Stage[] = ["Assess", "Quote", "Job", "Invoice", "Paid", "Closed"];
const stageForStatus: Record<RequestStatus, Stage> = {
  NEW: "Assess",
  ASSESSMENT_SCHEDULED: "Assess",
  AWAITING_QUOTE: "Quote",
  QUOTE_OUT: "Quote",
  QUOTE_DECISION: "Quote",
  JOB_TO_CREATE: "Job",
  JOB_TO_SCHEDULE: "Job",
  JOB_SCHEDULED: "Job",
  READY_TO_INVOICE: "Invoice",
  INVOICE_DRAFT: "Invoice",
  INVOICED: "Invoice",
  CLOSURE_TO_CONFIRM: "Invoice",
  PAID: "Paid",
  CLOSED: "Closed",
};

export function RequestProgress({
  status,
  closeReason,
}: {
  status: RequestStatus;
  closeReason: CloseReason | null;
}) {
  const current = stageForStatus[status];
  return (
    <div className="request-progress">
      <p>Request progress</p>
      <ol className="stepper" aria-label="Request progress">
        {stages.map((stage, index) => {
          const paid = stage === "Paid" && status === "CLOSED" && closeReason === "PAID";
          const state = stage === current ? "current" : paid ? "complete" : "upcoming";
          return (
            <li
              key={stage}
              className={`step ${state}`}
              aria-current={state === "current" ? "step" : undefined}
            >
              <span className="step-number" aria-hidden="true">
                {index + 1}
              </span>
              <span>{stage}</span>
              {paid ? <span>(confirmed)</span> : null}
            </li>
          );
        })}
      </ol>
      <p className="supporting">Current stage; work may follow a different order.</p>
    </div>
  );
}
