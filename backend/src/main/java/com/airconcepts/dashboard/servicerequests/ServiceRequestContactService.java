package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** On-demand Xero contact creation. Contract skeleton; implemented in a following commit. */
@Service
public class ServiceRequestContactService {
  public ServiceRequestContactResult create(CurrentUser user, UUID id, ServiceRequestContactCreate body) { throw pending(); }
  private static ApiFailure pending() {
    return new ApiFailure(HttpStatus.NOT_IMPLEMENTED, "NOT_IMPLEMENTED", "Service requests are not available yet.");
  }
}
