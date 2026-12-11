package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Per-entity overdue threshold and Xero short code. Contract skeleton; implemented in a following commit. */
@Service
public class ServiceRequestSettingsService {
  public ServiceRequestSettings get(CurrentUser user, UUID entity) { throw pending(); }
  public ServiceRequestSettings save(CurrentUser user, ServiceRequestSettingsUpdate body) { throw pending(); }
  private static ApiFailure pending() {
    return new ApiFailure(HttpStatus.NOT_IMPLEMENTED, "NOT_IMPLEMENTED", "Service requests are not available yet.");
  }
}
