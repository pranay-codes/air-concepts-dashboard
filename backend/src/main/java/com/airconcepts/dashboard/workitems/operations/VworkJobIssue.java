package com.airconcepts.dashboard.workitems.operations;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * DEF-085/DEF-086: why a work item's vWork job needs attention. Stored on the work item without bumping its version, so
 * recording a problem never invalidates a form someone has open.
 */
public enum VworkJobIssue {
  SITE_ADDRESS_INVALID, DETAILS_INCOMPLETE, TEMPLATE_UNAVAILABLE, ASSET_FAILED, STEP_ADDRESSES_NOT_SET;

  /** A null issue clears it. A failure to note it never changes the outcome of the job or the sync. */
  static void record(JdbcTemplate jdbc, UUID entity, UUID item, VworkJobIssue issue) {
    try {
      jdbc.update("update public.work_items set vwork_job_issue=? where entity_id=? and id=?",
          issue == null ? null : issue.name(), entity, item);
    } catch (RuntimeException failure) {
      org.slf4j.LoggerFactory.getLogger(VworkJobIssue.class).warn("vWork job issue {} could not be stored for work item {}", issue, item);
    }
  }
}
