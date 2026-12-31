package com.airconcepts.dashboard.scheduling;

import static com.airconcepts.dashboard.scheduling.ScheduleViews.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.*;
import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.web.ApiFailure;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/** FR-01: breakdown and maintenance work is booked from a service request without a quote; other work still needs its job. */
class ScheduleBookingTest {
  static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");
  final ScheduleRepository repo = mock(ScheduleRepository.class);
  final EntityService entities = mock(EntityService.class);
  final ScheduleRequestHooks hooks = mock(ScheduleRequestHooks.class);
  final ScheduleService service = new ScheduleService(repo, entities, Clock.fixed(NOW, ZoneOffset.UTC), hooks);
  final UUID entity = UUID.randomUUID(), id = UUID.randomUUID(), request = UUID.randomUUID(), worker = UUID.randomUUID(), job = UUID.randomUUID();
  final CurrentUser user = new CurrentUser(worker.toString(), Role.STANDARD_USER);

  @BeforeEach void setUp() {
    when(repo.connected(entity)).thenReturn(true);
    when(repo.employeesValid(any(), any())).thenReturn(true);
    request("12 Queen Street, Auckland", "021 555 000", true);
  }
  void request(String site, String phone, boolean contact) {
    when(repo.bookingRequest(entity, request)).thenReturn(Optional.of(
        new ScheduleRepository.BookingRequest("Acme", "Alex 021 555 000", site, "No cooling", phone, contact)));
  }
  ScheduleDraft draft(String type, UUID jobId, UUID serviceRequest, UUID booking, int version) {
    return new ScheduleDraft(entity, "OPERATIONAL", jobId, "Typed over", null, "Typed over", null, "Gate code 1", NOW.plusSeconds(3600),
        NOW.plusSeconds(7200), List.of(worker), null, version, null, null, serviceRequest, type, booking);
  }
  ScheduleEntry entry(String type, UUID jobId, UUID booking, String bookingStatus) {
    return new ScheduleEntry(id, entity, "Services", "OPERATIONAL", jobId, jobId == null ? null : "77", "Acme", "Alex", "12 Queen Street", "No cooling", "",
        NOW.plusSeconds(3600), NOW.plusSeconds(7200), List.of(worker), null, "SCHEDULED", null, "PENDING", null, null, null, 0, null, null, null, null, null,
        request, "SR-0001", null, "", false, null, null, type, booking, bookingStatus);
  }
  ScheduleDraft inserted(ScheduleDraft draft) {
    when(repo.find(id)).thenReturn(Optional.empty(), Optional.of(entry(draft.jobType(), null, id, "QUEUED")));
    assertThat(service.save(user, id, draft).saved()).isTrue();
    var sent = ArgumentCaptor.forClass(ScheduleDraft.class);
    verify(repo).insert(eq(id), sent.capture(), eq(worker), any());
    return sent.getValue();
  }

  @ParameterizedTest @ValueSource(strings = {"BREAKDOWN", "MAINTENANCE"})
  void fr01_aRequestIsBookedWithoutAQuoteUsingTheRequestsOwnDetails(String type) {
    var saved = inserted(draft(type, null, request, null, -1));
    verify(repo).createBooking(id, entity, request, type, worker);
    verify(hooks).requireLinkable(user, entity, request);
    verify(hooks).changed(request);
    assertThat(saved.bookingId()).isEqualTo(id);
    assertThat(saved.jobId()).isNull();
    assertThat(saved.customerName()).isEqualTo("Acme");
    assertThat(saved.siteAddress()).isEqualTo("12 Queen Street, Auckland");
    assertThat(saved.description()).isEqualTo("No cooling");
    assertThat(saved.notes()).isEqualTo("Gate code 1");
  }

  @Test void fr01_supplyAndInstallationAndUntypedWorkStillNeedTheirVworkJob() {
    for (String type : Arrays.asList("SUPPLY_INSTALLATION", null))
      assertThatThrownBy(() -> service.save(user, id, draft(type, null, request, null, -1))).hasMessageContaining("Choose the vWork job");
    verify(repo, never()).createBooking(any(), any(), any(), any(), any());
    verify(repo, never()).insert(any(), any(), any(), any());
  }
  @Test void fr01_anUnknownTypeOrATypeOnAQuotingAppointmentIsRefused() {
    assertThatThrownBy(() -> service.save(user, id, draft("CALL_OUT", null, request, null, -1))).hasMessageContaining("listed job type");
    var quoting = new ScheduleDraft(entity, "QUOTING", null, "Acme", "021", "Auckland", "Visit", "", NOW.plusSeconds(3600), NOW.plusSeconds(7200),
        List.of(worker), worker, -1, null, null, request, "BREAKDOWN", null);
    assertThatThrownBy(() -> service.save(user, id, quoting)).hasMessageContaining("listed job type");
  }
  ScheduleDraft visit(UUID serviceRequest, int version) {
    return new ScheduleDraft(entity, "QUOTING", null, "Typed over", "Typed over", "Typed over", "Typed over", "Gate code 1", NOW.plusSeconds(3600),
        NOW.plusSeconds(7200), List.of(worker), worker, version, null, serviceRequest == null ? UUID.randomUUID() : null, serviceRequest);
  }
  @Test void fr01_aNewVisitTakesItsDetailsFromItsRequest() {
    when(repo.find(id)).thenReturn(Optional.empty(), Optional.of(entry("BREAKDOWN", null, id, "QUEUED")));
    service.save(user, id, visit(request, -1));
    verify(repo).insert(eq(id), argThat(saved -> saved.customerName().equals("Acme") && saved.contactDetails().equals("Alex 021 555 000")
        && saved.siteAddress().equals("12 Queen Street, Auckland") && saved.description().equals("No cooling")
        && saved.notes().equals("Gate code 1") && saved.serviceRequestId().equals(request)), eq(worker), any());
  }
  @Test void fr01_aVisitWithoutARequestKeepsWhatWasTyped() {
    when(repo.find(id)).thenReturn(Optional.empty(), Optional.of(entry("BREAKDOWN", null, id, "QUEUED")));
    service.save(user, id, visit(null, -1));
    verify(repo).insert(eq(id), argThat(saved -> saved.siteAddress().equals("Typed over") && saved.description().equals("Typed over")), eq(worker), any());
  }
  @Test void fr01_aBookingNeedsAServiceRequest() {
    assertThatThrownBy(() -> service.save(user, id, draft("BREAKDOWN", null, null, null, -1))).hasMessageContaining("service request");
  }
  @Test void fr01_everythingMissingFromTheRequestIsNamedAndNothingIsSaved() {
    request("PO Box 12, Auckland", " ", false);
    assertThatThrownBy(() -> service.save(user, id, draft("BREAKDOWN", null, request, null, -1))).isInstanceOfSatisfying(ApiFailure.class, f -> {
      assertThat(f.code()).isEqualTo("SCHEDULE_REQUEST_INCOMPLETE");
      assertThat(f.getMessage()).contains("a physical site address, a phone number and a Xero contact");
    });
    request("12 Queen Street, Auckland", null, true);
    assertThatThrownBy(() -> service.save(user, id, draft("BREAKDOWN", null, request, null, -1))).hasMessageContaining("Add a phone number to the service request");
    verify(repo, never()).insert(any(), any(), any(), any());
  }
  @Test void fr01_aRequestOfAnotherEntityIsRefused() {
    doThrow(new IllegalStateException("other entity")).when(hooks).requireLinkable(user, entity, request);
    assertThatThrownBy(() -> service.save(user, id, draft("BREAKDOWN", null, request, null, -1))).hasMessage("other entity");
    verify(repo, never()).createBooking(any(), any(), any(), any(), any());
  }
  @Test void fr01_aSecondDayJoinsTheSameBookingAndItsVworkJob() {
    UUID first = UUID.randomUUID();
    when(repo.booking(entity, first)).thenReturn(Optional.of(new ScheduleRepository.Booking(first, request, "MAINTENANCE", "SUCCEEDED", job)));
    when(repo.job(entity, job)).thenReturn(Optional.of(new ScheduleChoice(job, entity, "77", "Acme", "", null)));
    var saved = inserted(draft("MAINTENANCE", null, request, first, -1));
    assertThat(saved.bookingId()).isEqualTo(first);
    assertThat(saved.jobId()).isEqualTo(job);
    verify(repo, never()).createBooking(any(), any(), any(), any(), any());
  }
  @Test void fr01_aFinishedJobTakesNoMoreDays() {
    UUID first = UUID.randomUUID();
    when(repo.booking(entity, first)).thenReturn(Optional.of(new ScheduleRepository.Booking(first, request, "MAINTENANCE", "SUCCEEDED", job)));
    assertThatThrownBy(() -> service.save(user, id, draft("MAINTENANCE", null, request, first, -1))).hasMessageContaining("Book the further work as a new job");
  }
  @Test void fr01_aDayCannotJoinAnotherRequestsBooking() {
    UUID first = UUID.randomUUID();
    when(repo.booking(entity, first)).thenReturn(Optional.of(new ScheduleRepository.Booking(first, UUID.randomUUID(), "MAINTENANCE", "QUEUED", null)));
    assertThatThrownBy(() -> service.save(user, id, draft("MAINTENANCE", null, request, first, -1))).hasMessageContaining("booking on this service request");
  }
  @Test void fr01_aPeriodAddedThroughTheVworkJobTakesTheBookingsType() {
    UUID first = UUID.randomUUID();
    when(repo.bookingForJob(entity, job)).thenReturn(Optional.of(new ScheduleRepository.Booking(first, request, "BREAKDOWN", "SUCCEEDED", job)));
    when(repo.job(entity, job)).thenReturn(Optional.of(new ScheduleChoice(job, entity, "77", "Acme", "", null)));
    var saved = inserted(draft(null, job, null, null, -1));
    assertThat(saved.jobType()).isEqualTo("BREAKDOWN");
    assertThat(saved.bookingId()).isEqualTo(first);
  }
  @Test void fr01_anExistingVworkJobCannotBeCalledABreakdown() {
    assertThatThrownBy(() -> service.save(user, id, draft("BREAKDOWN", job, null, null, -1))).hasMessageContaining("from its service request");
  }
  @Test void fr01_aRepeatedSaveReturnsTheSameBooking() {
    when(repo.find(id)).thenReturn(Optional.of(entry("BREAKDOWN", null, id, "QUEUED")));
    when(repo.sameCreate(eq(id), eq(worker), any())).thenReturn(true);
    assertThat(service.save(user, id, draft("BREAKDOWN", null, request, null, -1)).saved()).isTrue();
    verify(repo, never()).createBooking(any(), any(), any(), any(), any());
  }
  @Test void fr01_theTypeCanChangeOnlyBeforeTheVworkJobExists() {
    when(repo.find(id)).thenReturn(Optional.of(entry("BREAKDOWN", null, id, "FAILED")));
    when(repo.booking(entity, id)).thenReturn(Optional.of(new ScheduleRepository.Booking(id, request, "BREAKDOWN", "FAILED", null)));
    service.save(user, id, draft("MAINTENANCE", null, request, id, 0));
    verify(repo).changeBookingType(entity, id, "MAINTENANCE");

    for (String status : List.of("PENDING", "UNKNOWN", "SUCCEEDED")) {
      when(repo.booking(entity, id)).thenReturn(Optional.of(new ScheduleRepository.Booking(id, request, "BREAKDOWN", status, null)));
      assertThatThrownBy(() -> service.save(user, id, draft("MAINTENANCE", null, request, id, 0))).hasMessageContaining("cannot be changed once");
    }
  }
  @Test void fr01_aFormOpenedBeforeTheJobWasCreatedStillSavesAgainstIt() {
    when(repo.find(id)).thenReturn(Optional.of(entry("BREAKDOWN", job, id, "SUCCEEDED")));
    when(repo.existingJob(entity, job)).thenReturn(true);
    service.save(user, id, draft("BREAKDOWN", null, request, id, 0));
    var sent = ArgumentCaptor.forClass(ScheduleDraft.class);
    verify(repo).update(eq(id), sent.capture(), eq(0));
    assertThat(sent.getValue().jobId()).isEqualTo(job);
  }
  @Test void fr01_onlyAnActiveBookingWithoutAJobIsSentToVwork() {
    when(repo.find(id)).thenReturn(Optional.of(entry("BREAKDOWN", null, id, "FAILED")));
    assertThat(service.bookingToCreate(user, id)).contains(id);
    when(repo.find(id)).thenReturn(Optional.of(entry("BREAKDOWN", job, id, "SUCCEEDED")));
    assertThat(service.bookingToCreate(user, id)).isEmpty();
    when(repo.find(id)).thenReturn(Optional.of(entry(null, job, null, null)));
    assertThat(service.bookingToCreate(user, id)).isEmpty();
  }
  @Test void fr01_retryRequiresEditPermissionEvenWhenTheEntryIsVisible() {
    var other = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
    when(repo.find(id)).thenReturn(Optional.of(entry("BREAKDOWN", null, id, "FAILED")));
    assertThatThrownBy(() -> service.bookingToCreate(other, id))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    when(repo.isServiceManager(entity, UUID.fromString(other.subject()))).thenReturn(true);
    assertThat(service.bookingToCreate(other, id)).contains(id);
  }
  @Test void fr01_standardUsersFollowTheExistingSchedulingRules() {
    var past = draft("BREAKDOWN", null, request, null, -1);
    var started = new ScheduleDraft(entity, "OPERATIONAL", null, null, null, null, null, "", NOW.minusSeconds(3600), NOW.plusSeconds(60), past.employeeIds(),
        null, -1, null, null, request, "BREAKDOWN", null);
    assertThatThrownBy(() -> service.save(user, id, started)).isInstanceOf(RuntimeException.class);
    verify(repo, never()).insert(any(), any(), any(), any());
  }
  @Test void fr01_entriesWithoutATypeKeepTheirStoredFingerprint() throws Exception {
    var json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(draft(null, job, null, null, -1));
    assertThat(json).doesNotContain("jobType").doesNotContain("bookingId");
  }
}
