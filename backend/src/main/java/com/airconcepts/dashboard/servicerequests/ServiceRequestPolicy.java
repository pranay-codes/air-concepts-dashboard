package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

/** Who may do what with a service request. Entity access is checked separately on every call. */
public final class ServiceRequestPolicy {
  private ServiceRequestPolicy() {}

  public static void view(CurrentUser user) { user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER); }

  public static boolean manager(CurrentUser user) {
    return user.hasFullAccess() || user.role() == Role.FINANCIAL_ADMIN;
  }

  /** New Request follows the Service Requests write grant, not the legacy role. */
  public static void create(CurrentUser user, ModulePermissionService permissions) {
    view(user);
    permissions.require(user, "requests", true);
  }

  /** Edit, reassign and link. serviceManager means the designated Service Manager of the request's entity. */
  public static void edit(CurrentUser user, boolean serviceManager) {
    view(user);
    if (!manager(user) && !serviceManager)
      throw new AccessDeniedException("Only a Director, Financial Admin or this entity's Service Manager can change this request.");
  }

  /** Unlink, close, reopen, delete and create a Xero contact. */
  public static void manage(CurrentUser user) { user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN); }

  public static void closeUnfinished(CurrentUser user, boolean confirmed) {
    user.requireRole(Role.DIRECTOR);
    if (!confirmed)
      throw new ApiFailure(HttpStatus.CONFLICT, "SERVICE_REQUEST_UNFINISHED_WORK",
          "A linked job is not finished. Confirm that you want to close the request anyway.");
  }
}
