package com.airconcepts.dashboard.workitems;

public enum WorkItemStage {
  /**
   * The Service Jobs workflow (GL-VJ-02): Quoted, To schedule, Job created, plus Closed. Job created is terminal; once vWork
   * confirms the job, scheduling, completion and invoicing are tracked on the vWork job, not on the work item.
   */
  QUOTED, TO_SCHEDULE, JOB_CREATED, CLOSED
}
