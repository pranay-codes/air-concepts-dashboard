package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vworkjobs.ExternalLinks;
import com.airconcepts.dashboard.web.ApiFailure;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

class ServiceRequestServiceTest {
  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-11T01:00:00Z"), ZoneOffset.UTC);
  final ServiceRequestRepository repo = mock(ServiceRequestRepository.class);
  final ServiceRequestRefresher refresher = mock(ServiceRequestRefresher.class);
  final EntityService entities = mock(EntityService.class);
  final ServiceRequestService service =
      new ServiceRequestService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repo, refresher, entities, ExternalLinks.withoutVwork(), CLOCK);
  final UUID entity = UUID.randomUUID(), otherEntity = UUID.randomUUID(), id = UUID.randomUUID(), sm = UUID.randomUUID();
  final CurrentUser director = user(Role.DIRECTOR), finance = user(Role.FINANCIAL_ADMIN), standard = user(Role.STANDARD_USER);

  static CurrentUser user(Role role) { return new CurrentUser(UUID.randomUUID().toString(), role); }
  static UUID actor(CurrentUser user) { return UUID.fromString(user.subject()); }

  @BeforeEach void setUp() {
    when(entities.get(any(), eq(entity))).thenReturn(new Entity(entity, "Services"));
    when(repo.team(entity)).thenReturn(new ServiceRequestRepository.Team(sm, null, 3));
    when(repo.activeStaff()).thenReturn(Set.of(sm));
  }

  ServiceRequestRepository.Row row(String status, int version) {
    return new ServiceRequestRepository.Row(id, entity, "Services", "SR-0001", "Kiwi Cafe", "021 000 000", "1 Queen Street",
        "No cooling", "", "PHONE", "", null, null, null, null, null, new ServiceRequestPerson(sm, "Sam", true), null, status,
        "ARRANGE_ASSESSMENT", Set.of(), 0, 0, CLOCK.instant(), LocalDate.of(2026, 12, 16), null, null, null,
        CLOCK.instant(), version, ServiceRequestContactFields.EMPTY);
  }

  void existing(String status, int version) { when(repo.find(id)).thenReturn(Optional.of(row(status, version))); }

  ServiceRequestDraft draft(UUID contact, int version) {
    return new ServiceRequestDraft(entity, " Kiwi Cafe ", "021 000 000", "1 Queen Street", "No cooling", null, null, null,
        null, null, contact, version);
  }

  ServiceRequestRepository.Linkable record(ServiceRequestRecordType type, UUID recordId, UUID owningEntity, UUID request,
      UUID quote, UUID job, String vworkJobId) {
    var value = new ServiceRequestRepository.Linkable(type, recordId, owningEntity, request, quote, job, vworkJobId, true);
    when(repo.record(type, recordId)).thenReturn(Optional.of(value));
    if (type == ServiceRequestRecordType.QUOTE) when(repo.activeQuote(owningEntity, recordId)).thenReturn(true);
    return value;
  }

  static void failsWith(HttpStatus status, ThrowingCallable call) {
    assertThatThrownBy(call).isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.status()).isEqualTo(status));
  }

  @Test void srFr06_standardUserMaySearchAppointmentsButNotQuotesOrJobs() {
    service.choices(standard, entity, ServiceRequestRecordType.APPOINTMENT, "");
    verify(repo).choices(eq(entity), eq(ServiceRequestRecordType.APPOINTMENT), anyString(), anyInt());
    assertThatThrownBy(() -> service.choices(standard, entity, ServiceRequestRecordType.QUOTE, ""))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.choices(standard, entity, ServiceRequestRecordType.JOB, ""))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr01_srFr03_srFr04_createTakesTheNextReferenceAndTheServiceManager() {
    when(repo.find(id)).thenReturn(Optional.empty(), Optional.of(row("NEW", 0)));
    when(repo.nextReference(entity)).thenReturn("SR-0001");
    var result = service.save(finance, id, draft(null, -1));
    assertThat(result.summary().reference()).isEqualTo("SR-0001");
    verify(repo).insert(eq(id), argThat(d -> d.customerName().equals("Kiwi Cafe") && d.source() == ServiceRequestSource.PHONE),
        eq("SR-0001"), eq(sm), isNull(), eq(actor(finance)), matches("[0-9a-f]{64}"));
    verify(repo).event(eq(entity), eq(id), eq(actor(finance)), eq("CREATED"), any(), any());
    verify(refresher).refresh(List.of(id));
  }

  @Test void srFr04_withNoServiceManagerTheRequestIsSavedUnowned() {
    when(repo.team(entity)).thenReturn(new ServiceRequestRepository.Team(null, null, 3));
    when(repo.find(id)).thenReturn(Optional.empty(), Optional.of(row("NEW", 0)));
    when(repo.nextReference(entity)).thenReturn("SR-0002");
    service.save(director, id, draft(null, -1));
    verify(repo).insert(eq(id), any(), eq("SR-0002"), isNull(), isNull(), any(), any());
  }

  @Test void srFr01_aStandardUserCannotCreateEvenAsServiceManager() {
    when(repo.isServiceManager(entity, actor(standard))).thenReturn(true);
    assertThatThrownBy(() -> service.save(standard, id, draft(null, -1))).isInstanceOf(AccessDeniedException.class);
    verify(repo, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test void srFr01_requiredFieldsAreEnforced() {
    var blank = new ServiceRequestDraft(entity, "Kiwi Cafe", "021", "  ", "No cooling", null, null, null, null, null, null, -1);
    failsWith(HttpStatus.BAD_REQUEST, () -> service.save(finance, id, blank));
  }

  ServiceRequestDraft split(String name, String email, String phone, String mobile) {
    return new ServiceRequestDraft(entity, "Kiwi Cafe", null, "1 Queen Street", "No cooling", null, null, null, null, null,
        null, -1, new ServiceRequestContactFields(name, email, phone, mobile));
  }

  @Test void srFr01_separateContactFieldsAreStoredAndSummarised() {
    when(repo.find(id)).thenReturn(Optional.empty(), Optional.of(row("NEW", 0)));
    when(repo.nextReference(entity)).thenReturn("SR-0001");
    service.save(finance, id, split(" Jo ", " jo@example.invalid ", "09 000 0000", " 021 000 000 "));
    verify(repo).insert(eq(id), argThat(d -> d.contactFields().equals(
        new ServiceRequestContactFields("Jo", "jo@example.invalid", "09 000 0000", "021 000 000"))
        && d.contactDetails().equals("Jo\njo@example.invalid\nPhone: 09 000 0000\nMobile: 021 000 000")),
        eq("SR-0001"), eq(sm), isNull(), eq(actor(finance)), any());
  }

  @Test void srFr01_anEmailPhoneOrMobileIsRequired() {
    failsWith(HttpStatus.BAD_REQUEST, () -> service.save(finance, id, split("Jo", "", " ", null)));
    failsWith(HttpStatus.BAD_REQUEST, () -> service.save(finance, id, split("", "", "", "")));
    verify(repo, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test void srFr01_anInvalidEmailIsRejected() {
    failsWith(HttpStatus.BAD_REQUEST, () -> service.save(finance, id, split("", "jo at example", "", "")));
    verify(repo, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test void srInt07_repeatingTheSameCreateReturnsTheSameRequestWithoutANewReference() {
    existing("NEW", 0);
    when(repo.sameCreate(eq(id), eq(actor(finance)), any())).thenReturn(true);
    assertThat(service.save(finance, id, draft(null, -1)).summary().id()).isEqualTo(id);
    verify(repo, never()).nextReference(any());
    verify(repo, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test void srInt07_reusingAnIdForADifferentRequestIsRejected() {
    existing("NEW", 0);
    failsWith(HttpStatus.CONFLICT, () -> service.save(finance, id, draft(null, -1)));
  }

  @Test void srInt02_aContactThatIsNotInThisEntitysOrganisationIsRejected() {
    var contact = UUID.randomUUID();
    when(repo.find(id)).thenReturn(Optional.empty());
    when(repo.contactTenant(entity, contact)).thenReturn(Optional.empty());
    failsWith(HttpStatus.BAD_REQUEST, () -> service.save(finance, id, draft(contact, -1)));
    verify(repo, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test void srInt02_theEntityOfARequestCannotChange() {
    existing("NEW", 0);
    var moved = new ServiceRequestDraft(otherEntity, "Kiwi Cafe", "021", "1 Queen Street", "No cooling", null, null, null,
        null, null, null, 0);
    failsWith(HttpStatus.BAD_REQUEST, () -> service.save(finance, id, moved));
  }

  @Test void srInt07_aStaleVersionIsRejected() {
    existing("NEW", 3);
    when(repo.update(any(), any(), any(), any(), eq(2))).thenReturn(0);
    failsWith(HttpStatus.CONFLICT, () -> service.save(finance, id, draft(null, 2)));
  }

  @Test void srInt07_anotherStandardUserCannotEditOrLink() {
    existing("NEW", 0);
    assertThatThrownBy(() -> service.save(standard, id, draft(null, 0))).isInstanceOf(AccessDeniedException.class);
    var link = new ServiceRequestLinkAction(0, ServiceRequestRecordType.QUOTE, UUID.randomUUID());
    assertThatThrownBy(() -> service.link(standard, id, link)).isInstanceOf(AccessDeniedException.class);
    verify(repo, never()).setLink(any(), any(), any(), any());
  }

  @Test void srFr06_srInt02_linkingARecordOfAnotherEntityIsRejected() {
    existing("NEW", 0);
    var quote = UUID.randomUUID();
    record(ServiceRequestRecordType.QUOTE, quote, otherEntity, null, null, null, null);
    failsWith(HttpStatus.NOT_FOUND,
        () -> service.link(finance, id, new ServiceRequestLinkAction(0, ServiceRequestRecordType.QUOTE, quote)));
    verify(repo, never()).setLink(any(), any(), any(), any());
  }

  @Test void srFr06_aRecordOnAnotherRequestIsRejected() {
    existing("NEW", 0);
    var quote = UUID.randomUUID();
    record(ServiceRequestRecordType.QUOTE, quote, entity, UUID.randomUUID(), null, null, null);
    failsWith(HttpStatus.CONFLICT,
        () -> service.link(finance, id, new ServiceRequestLinkAction(0, ServiceRequestRecordType.QUOTE, quote)));
    verify(repo, never()).setLink(any(), any(), any(), any());
  }

  @Test void srFr07_linkingAQuoteBringsItsJob() {
    existing("NEW", 0);
    when(repo.bump(id, 0)).thenReturn(1);
    var quote = UUID.randomUUID();
    var job = UUID.randomUUID();
    record(ServiceRequestRecordType.QUOTE, quote, entity, null, null, null, "9001");
    when(repo.jobForQuote(entity, "9001")).thenReturn(Optional.of(
        new ServiceRequestRepository.Linkable(ServiceRequestRecordType.JOB, job, entity, null, null, null, "9001", true)));
    service.link(finance, id, new ServiceRequestLinkAction(0, ServiceRequestRecordType.QUOTE, quote));
    verify(repo).matchOnlyAwaitingVisit(entity, id, quote, actor(finance));
    verify(repo).setLink(ServiceRequestRecordType.QUOTE, entity, quote, id);
    verify(repo).setLink(ServiceRequestRecordType.JOB, entity, job, id);
    verify(refresher).refresh(List.of(id));
  }

  @Test void bug02_invoiceLocksBothLinkAndUnlink() {
    existing("NEW", 0);
    var visit = UUID.randomUUID();
    var type = ServiceRequestRecordType.APPOINTMENT;
    var action = new ServiceRequestLinkAction(0, type, visit);
    when(repo.visitInvoiceLocksRequest(entity, visit)).thenReturn(true);
    record(type, visit, entity, null, null, null, null);
    assertThatThrownBy(() -> service.link(finance, id, action)).hasMessageContaining("invoice");
    record(type, visit, entity, id, null, null, null);
    assertThatThrownBy(() -> service.unlink(finance, id, action)).hasMessageContaining("invoice");
    verify(repo, never()).setLink(any(), any(), any(), any());
  }

  @Test void srFr06_standardUserMayLinkSameEntityAppointment() {
    existing("NEW", 0);
    when(repo.bump(id, 0)).thenReturn(1);
    var visit = UUID.randomUUID();
    record(ServiceRequestRecordType.APPOINTMENT, visit, entity, null, null, null, null);
    service.link(standard, id, new ServiceRequestLinkAction(0, ServiceRequestRecordType.APPOINTMENT, visit));
    verify(repo).setLink(ServiceRequestRecordType.APPOINTMENT, entity, visit, id);
  }

  @Test void srFr07_linkingAnAssessmentVisitBringsItsQuote() {
    existing("NEW", 0);
    when(repo.bump(id, 0)).thenReturn(1);
    var visit = UUID.randomUUID();
    var quote = UUID.randomUUID();
    record(ServiceRequestRecordType.APPOINTMENT, visit, entity, null, quote, null, null);
    record(ServiceRequestRecordType.QUOTE, quote, entity, null, null, null, null);
    service.link(finance, id, new ServiceRequestLinkAction(0, ServiceRequestRecordType.APPOINTMENT, visit));
    verify(repo).setLink(ServiceRequestRecordType.APPOINTMENT, entity, visit, id);
    verify(repo).setLink(ServiceRequestRecordType.QUOTE, entity, quote, id);
  }

  @Test void srFr06_theEntityServiceManagerMayLinkButNotUnlink() {
    existing("NEW", 0);
    when(repo.isServiceManager(entity, actor(standard))).thenReturn(true);
    when(repo.bump(id, 0)).thenReturn(1);
    var quote = UUID.randomUUID();
    record(ServiceRequestRecordType.QUOTE, quote, entity, null, null, null, null);
    var action = new ServiceRequestLinkAction(0, ServiceRequestRecordType.QUOTE, quote);
    service.link(standard, id, action);
    verify(repo).setLink(ServiceRequestRecordType.QUOTE, entity, quote, id);
    assertThatThrownBy(() -> service.unlink(standard, id, action)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr07_unlinkingAQuoteAlsoRemovesItsJobAndWorkPeriods() {
    existing("JOB_SCHEDULED", 1);
    when(repo.bump(id, 1)).thenReturn(1);
    var quote = UUID.randomUUID();
    var job = UUID.randomUUID();
    record(ServiceRequestRecordType.QUOTE, quote, entity, id, null, null, "9001");
    when(repo.jobForQuote(entity, "9001")).thenReturn(Optional.of(
        new ServiceRequestRepository.Linkable(ServiceRequestRecordType.JOB, job, entity, id, null, null, "9001", true)));
    service.unlink(finance, id, new ServiceRequestLinkAction(1, ServiceRequestRecordType.QUOTE, quote));
    verify(repo).detachQuoteFromVisits(entity, id, quote);
    verify(repo).setLink(ServiceRequestRecordType.QUOTE, entity, quote, null);
    verify(repo).setLink(ServiceRequestRecordType.JOB, entity, job, null);
    verify(repo).unlinkWorkPeriods(entity, job, id);
  }

  @Test void srFr06_aJobCannotBeRemovedWhileItsQuoteStays() {
    existing("JOB_SCHEDULED", 1);
    var job = UUID.randomUUID();
    record(ServiceRequestRecordType.JOB, job, entity, id, null, null, "9001");
    when(repo.quoteForJob(entity, "9001")).thenReturn(Optional.of(new ServiceRequestRepository.Linkable(
        ServiceRequestRecordType.QUOTE, UUID.randomUUID(), entity, id, null, null, "9001", true)));
    failsWith(HttpStatus.CONFLICT,
        () -> service.unlink(finance, id, new ServiceRequestLinkAction(1, ServiceRequestRecordType.JOB, job)));
    verify(repo, never()).setLink(any(), any(), any(), any());
  }

  @Test void srFr09_closingRecordsTheReasonAndNote() {
    existing("CLOSURE_TO_CONFIRM", 2);
    when(repo.closeIfVersion(id, ServiceRequestCloseReason.RESOLVED, "Fixed on site", CLOCK.instant(), 2)).thenReturn(1);
    service.close(finance, id, new ServiceRequestClose(2, ServiceRequestCloseReason.RESOLVED, " Fixed on site ", false));
    verify(repo).closeIfVersion(id, ServiceRequestCloseReason.RESOLVED, "Fixed on site", CLOCK.instant(), 2);
    verify(repo).event(eq(entity), eq(id), eq(actor(finance)), eq("CLOSED"), any(), any());
  }

  @Test void srFr09_aStandardUserCannotClose() {
    existing("NEW", 0);
    when(repo.isServiceManager(entity, actor(standard))).thenReturn(true);
    assertThatThrownBy(() -> service.close(standard, id,
        new ServiceRequestClose(0, ServiceRequestCloseReason.OTHER, "x", true))).isInstanceOf(AccessDeniedException.class);
  }

  @Test void srFr09_onlyADirectorWhoConfirmsMayCloseWithAnUnfinishedJob() {
    existing("JOB_SCHEDULED", 0);
    when(repo.hasUnfinishedJob(id)).thenReturn(true);
    var confirmed = new ServiceRequestClose(0, ServiceRequestCloseReason.OTHER, "Customer cancelled", true);
    assertThatThrownBy(() -> service.close(finance, id, confirmed)).isInstanceOf(AccessDeniedException.class);
    failsWith(HttpStatus.CONFLICT, () -> service.close(director, id,
        new ServiceRequestClose(0, ServiceRequestCloseReason.OTHER, "Customer cancelled", false)));
    verify(repo, never()).closeIfVersion(any(), any(), any(), any(), anyInt());
    when(repo.closeIfVersion(eq(id), eq(ServiceRequestCloseReason.OTHER), eq("Customer cancelled"), any(), eq(0))).thenReturn(1);
    service.close(director, id, confirmed);
    verify(repo).closeIfVersion(eq(id), eq(ServiceRequestCloseReason.OTHER), eq("Customer cancelled"), any(), eq(0));
  }

  @Test void srFr09_reopenIsForDirectorAndFinancialAdminAndIsRepeatable() {
    existing("CLOSED", 4);
    service.reopen(finance, id, new ServiceRequestReopen(4));
    verify(repo).reopen(id, CLOCK.instant());
    existing("NEW", 5);
    service.reopen(finance, id, new ServiceRequestReopen(4));
    verify(repo, times(1)).reopen(any(), any());
  }

  @Test void srFr08_anyUserMayReassignWhoTheRequestIsWithUntilTheNextStep() {
    UUID alex = UUID.randomUUID();
    when(repo.activeStaff()).thenReturn(Set.of(sm, alex));
    existing("AWAITING_QUOTE", 3);
    when(repo.setAssignee(id, alex, "AWAITING_QUOTE:ARRANGE_ASSESSMENT", 3)).thenReturn(1);
    service.assign(standard, id, new ServiceRequestAssign(3, alex));
    verify(refresher).refresh(List.of(id));
    verify(repo).setAssignee(id, alex, "AWAITING_QUOTE:ARRANGE_ASSESSMENT", 3);
    verify(repo).event(eq(entity), eq(id), eq(actor(standard)), eq("ASSIGNEE_CHANGED"), any(), any());
  }

  @Test void srFr08_theAssigneeMustBeActiveStaff() {
    existing("AWAITING_QUOTE", 3);
    failsWith(HttpStatus.BAD_REQUEST, () -> service.assign(standard, id, new ServiceRequestAssign(3, UUID.randomUUID())));
    verify(repo, never()).setAssignee(any(), any(), any(), anyInt());
  }

  @Test void srFr08_aStaleVersionOrClosedRequestCannotBeReassigned() {
    existing("AWAITING_QUOTE", 3);
    failsWith(HttpStatus.CONFLICT, () -> service.assign(standard, id, new ServiceRequestAssign(2, sm)));
    existing("CLOSED", 3);
    failsWith(HttpStatus.CONFLICT, () -> service.assign(standard, id, new ServiceRequestAssign(3, sm)));
    verify(repo, never()).setAssignee(any(), any(), any(), anyInt());
  }

  @Test void srInt02_aRequestOfAnotherEntityCannotBeReassigned() {
    existing("AWAITING_QUOTE", 3);
    when(entities.get(any(), eq(entity))).thenThrow(new ApiFailure(HttpStatus.NOT_FOUND, "RECORD_UNAVAILABLE", "x"));
    failsWith(HttpStatus.NOT_FOUND, () -> service.assign(standard, id, new ServiceRequestAssign(3, sm)));
    verify(repo, never()).setAssignee(any(), any(), any(), anyInt());
  }

  @Test void srInt07_standardUsersDoNotReceiveQuoteAmounts() {
    existing("QUOTE_OUT", 0);
    when(repo.quotes(entity, id)).thenReturn(List.of(new ServiceRequestRepository.Quote(UUID.randomUUID(), "QU-0001", "SENT",
        "QUOTED", LocalDate.of(2026, 12, 1), null, null, "100.00", "NZD", UUID.randomUUID())));
    var hidden = service.get(standard, id).quotes().get(0);
    assertThat(hidden.total()).isNull();
    assertThat(hidden.currency()).isNull();
    assertThat(hidden.expired()).isTrue();
    assertThat(service.get(finance, id).quotes().get(0).total()).isEqualTo("100.00");
  }

  @Test void def004_standardUsersSeeTheQuoteNumberButNoXeroLink() {
    existing("QUOTE_OUT", 0);
    var xeroQuote = UUID.randomUUID();
    when(repo.quotes(entity, id)).thenReturn(List.of(new ServiceRequestRepository.Quote(UUID.randomUUID(), "QU-0040", "ACCEPTED",
        "TO_SCHEDULE", LocalDate.of(2026, 12, 26), null, null, "100.00", "NZD", xeroQuote)));
    var hidden = service.get(standard, id).quotes().get(0);
    assertThat(hidden.quoteNumber()).isEqualTo("QU-0040");
    assertThat(hidden.xeroUrl()).isNull();
    assertThat(service.get(finance, id).quotes().get(0).xeroUrl()).isEqualTo("https://go.xero.com/app/quotes/edit/" + xeroQuote);
    assertThat(service.get(director, id).quotes().get(0).xeroUrl()).isEqualTo("https://go.xero.com/app/quotes/edit/" + xeroQuote);
  }

  @Test void def011_onlyDirectorsAndFinancialAdminsGetTheInvoiceEditLink() {
    existing("INVOICE_DRAFT", 0);
    var job = UUID.randomUUID();
    var uninvoiced = UUID.randomUUID();
    var invoice = UUID.randomUUID();
    when(repo.jobs(entity, id)).thenReturn(List.of(
        new ServiceRequestJob(job, "8001", "104", "completed", "INVOICE_CREATED", true, "Jay", "INV-7", "DRAFT", null),
        new ServiceRequestJob(uninvoiced, "8002", "105", "open", "NOT_COMPLETED", false, null, null, null, null)));
    when(repo.currentInvoiceIds(entity, id)).thenReturn(Map.of(job, invoice));
    when(repo.shortCode(entity)).thenReturn("!abc12");
    for (var user : List.of(director, finance)) {
      var jobs = service.get(user, id).jobs();
      assertThat(jobs.get(0).invoiceUrl()).isEqualTo("https://go.xero.com/app/!abc12/invoicing/edit/" + invoice);
      assertThat(jobs.get(1).invoiceUrl()).isNull();
    }
    var hidden = service.get(standard, id).jobs().get(0);
    assertThat(hidden.invoiceNumber()).isEqualTo("INV-7");
    assertThat(hidden.invoiceUrl()).isNull();
  }

  @Test void invNav01_jobsCarryTheEntitysCurrentInvoiceIdForEveryRoleButNeverAnotherOrganisations() {
    existing("INVOICE_DRAFT", 0);
    var job = UUID.randomUUID();
    var otherOrganisation = UUID.randomUUID();
    var invoice = UUID.randomUUID();
    when(repo.jobs(entity, id)).thenReturn(List.of(
        new ServiceRequestJob(job, "8001", "104", "completed", "INVOICE_CREATED", true, "Jay", "INV-7", "DRAFT", null),
        new ServiceRequestJob(otherOrganisation, "8002", "105", "completed", "INVOICE_CREATED", true, "Jay", "INV-8", "DRAFT", null)));
    when(repo.currentInvoiceIds(entity, id)).thenReturn(Map.of(job, invoice)); // the repository drops other organisations' invoices
    for (var user : List.of(director, finance, standard)) {
      var jobs = service.get(user, id).jobs();
      assertThat(jobs.get(0).invoiceId()).isEqualTo(invoice);
      assertThat(jobs.get(1).invoiceId()).isNull();
    }
  }

  @Test void srFr08_capabilitiesFollowTheRoleAndStatus() {
    existing("NEW", 0);
    var view = service.get(standard, id).capabilities();
    assertThat(view.edit()).isFalse();
    assertThat(view.close()).isFalse();
    var managed = service.get(finance, id).capabilities();
    assertThat(managed.edit()).isTrue();
    assertThat(managed.close()).isTrue();
    assertThat(managed.reopen()).isFalse();
  }

  @Test void srFr21_theListIsLimitedToAuthorisedEntities() {
    when(entities.list(finance)).thenReturn(List.of(new Entity(entity, "Services")));
    when(repo.counts(any(), any(), any())).thenReturn(new ServiceRequestRepository.Counts(0, 0, 0, 0));
    service.list(finance, null, ServiceRequestFilter.OPEN, null, "", 1, ServiceRequestSort.WAITING,
        ServiceRequestSortDirection.DESC);
    verify(refresher).refreshEntities(List.of(entity));
    verify(repo).list(eq(List.of(entity)), eq(ServiceRequestFilter.OPEN), isNull(), eq(""), eq(actor(finance)),
        eq(LocalDate.of(2026, 12, 11)), eq(ServiceRequestSort.WAITING), eq(ServiceRequestSortDirection.DESC), eq(51),
        eq(0));
  }

  @Test void srUx03_theChosenSortAppliesAcrossPages() {
    when(entities.list(finance)).thenReturn(List.of(new Entity(entity, "Services")));
    when(repo.counts(any(), any(), any())).thenReturn(new ServiceRequestRepository.Counts(0, 0, 0, 0));
    service.list(finance, null, ServiceRequestFilter.OPEN, null, "", 2, ServiceRequestSort.CUSTOMER,
        ServiceRequestSortDirection.ASC);
    verify(repo).list(eq(List.of(entity)), eq(ServiceRequestFilter.OPEN), isNull(), eq(""), eq(actor(finance)),
        eq(LocalDate.of(2026, 12, 11)), eq(ServiceRequestSort.CUSTOMER), eq(ServiceRequestSortDirection.ASC), eq(51),
        eq(50));
  }

  @Test void srFr24_aRequestPastItsDateIsFlaggedOverdue() {
    var late = row("NEW", 0);
    when(repo.find(id)).thenReturn(Optional.of(new ServiceRequestRepository.Row(late.id(), entity, "Services", "SR-0001",
        "Kiwi Cafe", "021", "1 Queen Street", "No cooling", "", "PHONE", "", null, null, null, null, null, late.owner(), null,
        "NEW", "ARRANGE_ASSESSMENT", Set.of("UNASSIGNED"), 0, 0, Instant.parse("2026-12-01T00:00:00Z"),
        LocalDate.of(2026, 12, 4), null, null, null, CLOCK.instant(), 0, ServiceRequestContactFields.EMPTY)));
    var summary = service.get(finance, id).summary();
    assertThat(summary.flags()).containsExactly(ServiceRequestFlag.UNASSIGNED, ServiceRequestFlag.OVERDUE);
    assertThat(summary.daysInStatus()).isEqualTo(10);
  }

  // ---- DEF-010 deletion

  static final ServiceRequestRepository.Usage UNUSED = new ServiceRequestRepository.Usage(0, 0, 0, 0, false, false);

  void deletable(int version, ServiceRequestRepository.Usage usage) {
    existing("NEW", version);
    when(repo.lifecycle(id)).thenReturn(Optional.of(new ServiceRequestRepository.Lifecycle(entity, "SR-0001", version, false)));
    when(repo.usage(entity, id)).thenReturn(usage);
    when(repo.softDelete(eq(id), any(), any(), eq(version))).thenReturn(1);
  }

  @Test void def010_aDirectorOrFinancialAdminDeletesAnUnusedRequestAndItIsAudited() {
    for (var user : List.of(director, finance)) {
      deletable(3, UNUSED);
      service.delete(user, id, 3);
      verify(repo).softDelete(id, actor(user), CLOCK.instant(), 3);
      verify(repo).event(eq(entity), eq(id), eq(actor(user)), eq("DELETED"), eq(Map.of("reference", "SR-0001")), eq(Map.of()));
    }
  }

  @Test void def010_theCheckAndTheDeleteHappenUnderTheSchedulingLock() {
    deletable(3, UNUSED);
    service.delete(director, id, 3);
    var order = inOrder(repo);
    order.verify(repo).lockScheduling();
    order.verify(repo).usage(entity, id);
    order.verify(repo).softDelete(eq(id), any(), any(), eq(3));
  }

  @Test void def010_aStandardUserCannotDeleteOrCheckEvenAsServiceManager() {
    deletable(3, UNUSED);
    when(repo.isServiceManager(entity, actor(standard))).thenReturn(true);
    assertThatThrownBy(() -> service.delete(standard, id, 3)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.deletion(standard, id)).isInstanceOf(AccessDeniedException.class);
    verify(repo, never()).softDelete(any(), any(), any(), anyInt());
    assertThat(service.get(standard, id).capabilities().delete()).isFalse();
    assertThat(service.get(director, id).capabilities().delete()).isTrue();
  }

  @Test void def010_anotherEntitysRequestCannotBeDeleted() {
    deletable(3, UNUSED);
    when(entities.get(any(), eq(entity))).thenThrow(new AccessDeniedException("Entity unavailable."));
    assertThatThrownBy(() -> service.delete(director, id, 3)).isInstanceOf(AccessDeniedException.class);
    verify(repo, never()).softDelete(any(), any(), any(), anyInt());
  }

  @Test void def010_everyKindOfLinkedRecordBlocksDeletionWithItsReason() {
    var cases = Map.of(
        new ServiceRequestRepository.Usage(1, 0, 0, 0, false, false), "1 appointment or work period is linked.",
        new ServiceRequestRepository.Usage(0, 2, 0, 0, false, false), "2 Xero quotes are linked.",
        new ServiceRequestRepository.Usage(0, 0, 1, 0, false, false), "1 vWork job is linked.",
        new ServiceRequestRepository.Usage(0, 0, 0, 1, false, false), "1 Xero invoice is linked.",
        new ServiceRequestRepository.Usage(0, 0, 0, 0, true, false), "A draft quote for it is still being created or confirmed in Xero.",
        new ServiceRequestRepository.Usage(0, 0, 0, 0, false, true), "Creating its customer in Xero has not been confirmed.");
    cases.forEach((usage, reason) -> {
      deletable(3, usage);
      var check = service.deletion(director, id);
      assertThat(check.deletable()).isFalse();
      assertThat(check.blockers()).containsExactly(reason);
      assertThatThrownBy(() -> service.delete(director, id, 3)).isInstanceOfSatisfying(ApiFailure.class, e -> {
        assertThat(e.code()).isEqualTo("SERVICE_REQUEST_NOT_DELETABLE");
        assertThat(e.getMessage()).contains(reason);
      });
    });
    verify(repo, never()).softDelete(any(), any(), any(), anyInt());
  }

  @Test void def010_theCheckReportsAnUnusedRequestAsDeletable() {
    deletable(3, UNUSED);
    assertThat(service.deletion(director, id))
        .isEqualTo(new ServiceRequestDeletion("SR-0001", 3, true, List.of()));
  }

  @Test void def010_aStaleVersionIsRefused() {
    deletable(4, UNUSED);
    failsWith(HttpStatus.CONFLICT, () -> service.delete(director, id, 3));
    verify(repo, never()).softDelete(any(), any(), any(), anyInt());
  }

  @Test void def010_repeatingADeleteChangesNothing() {
    when(repo.lifecycle(id)).thenReturn(Optional.of(new ServiceRequestRepository.Lifecycle(entity, "SR-0001", 4, true)));
    service.delete(director, id, 3);
    verify(repo, never()).softDelete(any(), any(), any(), anyInt());
    verify(repo, never()).event(any(), any(), any(), any(), any(), any());
  }

  @Test void def010_aDeletedRequestIsUnavailableAndItsIdCannotBeReused() {
    when(repo.find(id)).thenReturn(Optional.empty());
    when(repo.lifecycle(id)).thenReturn(Optional.of(new ServiceRequestRepository.Lifecycle(entity, "SR-0001", 4, true)));
    failsWith(HttpStatus.NOT_FOUND, () -> service.get(director, id));
    failsWith(HttpStatus.NOT_FOUND, () -> service.deletion(director, id));
    failsWith(HttpStatus.CONFLICT, () -> service.save(director, id, draft(null, -1)));
    verify(repo, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }
}
