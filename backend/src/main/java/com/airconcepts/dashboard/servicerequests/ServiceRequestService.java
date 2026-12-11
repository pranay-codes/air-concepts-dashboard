package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Service request records, links and lifecycle. Contract skeleton; implemented in a following commit. */
@Service
public class ServiceRequestService {
  public ServiceRequestPage list(CurrentUser user, UUID entity, ServiceRequestFilter filter, ServiceRequestStatus status, String search, int page) { throw pending(); }
  public ServiceRequestDetail get(CurrentUser user, UUID id) { throw pending(); }
  public ServiceRequestDetail save(CurrentUser user, UUID id, ServiceRequestDraft draft) { throw pending(); }
  public ServiceRequestTimeline timeline(CurrentUser user, UUID id) { throw pending(); }
  public ServiceRequestDetail close(CurrentUser user, UUID id, ServiceRequestClose body) { throw pending(); }
  public ServiceRequestDetail reopen(CurrentUser user, UUID id, ServiceRequestReopen body) { throw pending(); }
  public ServiceRequestDetail link(CurrentUser user, UUID id, ServiceRequestLinkAction body) { throw pending(); }
  public ServiceRequestDetail unlink(CurrentUser user, UUID id, ServiceRequestLinkAction body) { throw pending(); }
  public ServiceRequestChoices choices(CurrentUser user, UUID entity, ServiceRequestRecordType type, String search) { throw pending(); }
  public List<ServiceRequestDuplicate> duplicates(CurrentUser user, UUID entity, String siteAddress, UUID contactId, UUID exclude) { throw pending(); }
  public List<ServiceRequestRecordLink> recordLinks(CurrentUser user, UUID entity, ServiceRequestRecordType type, UUID recordId) { throw pending(); }
  public ServiceRequestMyWork myWork(CurrentUser user, UUID entity) { throw pending(); }
  private static ApiFailure pending() {
    return new ApiFailure(HttpStatus.NOT_IMPLEMENTED, "NOT_IMPLEMENTED", "Service requests are not available yet.");
  }
}
