package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.xero.XeroSettings;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Per-entity overdue threshold and Xero organisation short code, plus the staff a request can be assigned to. */
@Service
public class ServiceRequestSettingsService {
  private static final Pattern SHORT_CODE = Pattern.compile("!?[A-Za-z0-9_-]{1,32}");
  private final ServiceRequestRepository repo;
  private final EntityService entities;
  private boolean contactCreation;

  public ServiceRequestSettingsService(ServiceRequestRepository repo, EntityService entities) {
    this.repo = repo;
    this.entities = entities;
  }

  @Autowired
  void setXeroSettings(XeroSettings settings) { this.contactCreation = settings.contactWriteEnabled(); }

  @Transactional(readOnly = true)
  public ServiceRequestSettings get(CurrentUser user, UUID entity) {
    ServiceRequestPolicy.view(user);
    entities.get(user, entity);
    var team = repo.team(entity);
    return new ServiceRequestSettings(entity, team.overdueWorkingDays(), repo.shortCode(entity), contactCreation,
        ServiceRequestPolicy.manager(user), user.role() == Role.DIRECTOR, repo.staff(), team.serviceManagerId(),
        repo.quoteExpiryDays(entity));
  }

  @Transactional
  public ServiceRequestSettings save(CurrentUser user, ServiceRequestSettingsUpdate body) {
    user.requireRole(Role.DIRECTOR);
    entities.get(user, body.entityId());
    if (body.overdueWorkingDays() < 1 || body.overdueWorkingDays() > 60)
      throw invalid("Choose between 1 and 60 working days.");
    Integer expiry = body.quoteExpiryDays();
    if (expiry != null && (expiry < 1 || expiry > 365)) throw invalid("Choose a quote expiry from 1 to 365 days.");
    String code = body.xeroShortCode() == null || body.xeroShortCode().isBlank() ? null : body.xeroShortCode().strip();
    if (code != null && !SHORT_CODE.matcher(code).matches())
      throw invalid("Enter the Xero organisation short code, for example !23abc.");
    if (!repo.saveShortCode(body.entityId(), code) && code != null)
      throw invalid("Connect this entity to Xero before saving a short code.");
    repo.saveOverdueDays(body.entityId(), body.overdueWorkingDays(), ServiceRequestService.actor(user));
    if (expiry != null) repo.saveQuoteExpiryDays(body.entityId(), expiry, ServiceRequestService.actor(user));
    return get(user, body.entityId());
  }

  private static ApiFailure invalid(String detail) { return new ApiFailure(HttpStatus.BAD_REQUEST, "SERVICE_REQUEST_INVALID", detail); }
}
