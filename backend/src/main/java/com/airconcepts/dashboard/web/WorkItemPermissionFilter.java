package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.workitems.WorkItemReadService;

/** Apply the same cross-module restrictions to every quote-detail response. */
final class WorkItemPermissionFilter {
  private WorkItemPermissionFilter() {}
  static WorkItemReadService.Detail filter(ModulePermissionService permissions, CurrentUser user, WorkItemReadService.Detail detail) {
    if (detail == null) return null;
    var jobs = permissions.effective(user, "vwork_jobs");
    return detail.forModules(jobs.allowsRead(), jobs.allowsWrite(),
        permissions.effective(user, "requests").allowsRead(), permissions.effective(user, "invoices").allowsRead());
  }
}
