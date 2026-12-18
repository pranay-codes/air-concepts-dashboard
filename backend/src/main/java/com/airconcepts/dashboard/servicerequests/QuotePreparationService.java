package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.scheduling.QuotePreparationRepository;
import com.airconcepts.dashboard.scheduling.ScheduleService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** QP-03: reading and editing saved quote details. Nothing here calls Xero. */
@Service
public class QuotePreparationService {
  private final QuotePreparationRepository preparations;
  private final ServiceRequestRepository requests;
  private final EntityService entities;
  private final ScheduleService schedules;

  public QuotePreparationService(QuotePreparationRepository preparations, ServiceRequestRepository requests,
      EntityService entities, ScheduleService schedules) {
    this.preparations = preparations;
    this.requests = requests;
    this.entities = entities;
    this.schedules = schedules;
  }

  public List<QuotePreparation> forRequest(CurrentUser user, UUID request) {
    var row = require(user, request);
    return preparations.forRequest(row.entityId(), request);
  }

  public QuotePreparation forVisit(CurrentUser user, UUID entry) {
    var visit = schedules.get(user, entry);
    if (visit.serviceRequestId() == null) throw unavailable();
    return find(visit.entityId(), visit.serviceRequestId(), entry);
  }

  @Transactional
  public QuotePreparation saveForVisit(CurrentUser user, UUID entry, QuotePreparationSave body) {
    var visit = schedules.quoteVisit(user, entry);
    if (visit.serviceRequestId() == null) throw unavailable();
    return save(user, visit.entityId(), visit.serviceRequestId(), entry, body);
  }

  @Transactional
  public QuotePreparation saveForRequest(CurrentUser user, UUID request, UUID entry, QuotePreparationSave body) {
    var row = require(user, request);
    if (row.closed())
      throw new ApiFailure(HttpStatus.CONFLICT, "SERVICE_REQUEST_CLOSED", "This request is closed. Reopen it before making changes.");
    return save(user, row.entityId(), request, entry, body);
  }

  private QuotePreparation save(CurrentUser user, UUID entity, UUID request, UUID entry, QuotePreparationSave body) {
    // Proves the visit belongs to this request and entity, and needs a quote.
    // QV-05: once a live quote exists, Xero is the record and the visit's details are no longer edited.
    if (find(entity, request, entry).quoted())
      throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_ALREADY_IN_XERO", "This request has a quote. Edit the quote instead.");
    if (!preparations.save(entry, entity, request, body.version(), ScheduleService.quoteLines(body.lines()),
        UUID.fromString(user.subject())))
      throw new ApiFailure(HttpStatus.CONFLICT, "QUOTE_DETAILS_CHANGED", "These quote details changed. Reload before saving.");
    return find(entity, request, entry);
  }

  private QuotePreparation find(UUID entity, UUID request, UUID entry) {
    return preparations.forRequest(entity, request).stream().filter(p -> p.entryId().equals(entry)).findFirst()
        .orElseThrow(QuotePreparationService::unavailable);
  }

  private ServiceRequestRepository.Row require(CurrentUser user, UUID id) {
    ServiceRequestPolicy.view(user);
    var row = requests.find(id).orElseThrow(QuotePreparationService::unavailable);
    entities.get(user, row.entityId());
    return row;
  }

  private static ApiFailure unavailable() {
    return new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "Quote details unavailable.");
  }
}
