package com.airconcepts.dashboard.scheduling;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.vworkjobs.VworkJobRecorder;
import com.airconcepts.dashboard.workitems.operations.CreateJobService;
import com.airconcepts.dashboard.xero.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.*;

/** FR-01: one booking makes one vWork job, whatever fails along the way. */
class ScheduledJobCreatorTest {
  static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");
  final UUID booking = UUID.randomUUID(), entity = UUID.randomUUID(), request = UUID.randomUUID(), contact = UUID.randomUUID(), tenant = UUID.randomUUID();
  final ScheduledJobRepository repo = mock(ScheduledJobRepository.class);
  final CreateJobService jobs = mock(CreateJobService.class);
  final VworkConnectionService connections = mock(VworkConnectionService.class);
  final VworkGroupsRepository groups = mock(VworkGroupsRepository.class);
  final XeroConnectionService xero = mock(XeroConnectionService.class);
  final XeroContactClient contacts = mock(XeroContactClient.class);
  final VworkJobRecorder recorder = mock(VworkJobRecorder.class);
  final ScheduleRequestHooks hooks = mock(ScheduleRequestHooks.class);
  final MockVworkClient client = spy(new MockVworkClient());
  final VworkCredential credential = new VworkCredential("synthetic");
  final TransactionTemplate tx = new TransactionTemplate() {
    @Override public <T> T execute(TransactionCallback<T> action) { return action.doInTransaction(new SimpleTransactionStatus()); }
    @Override public void executeWithoutResult(Consumer<org.springframework.transaction.TransactionStatus> action) { action.accept(new SimpleTransactionStatus()); }
  };
  final ScheduledJobCreator creator = new ScheduledJobCreator(repo, jobs, connections, groups, xero, contacts, recorder, hooks, tx,
      Clock.fixed(NOW, ZoneOffset.UTC));

  @BeforeEach void setUp() {
    claim("1", "12 Queen Street, Auckland");
    when(jobs.available()).thenReturn(true);
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("r", credential, client, true));
    when(repo.groups(entity)).thenReturn(List.of("9001"));
    when(repo.entityName(entity)).thenReturn("Services");
    when(repo.succeeded(any(), any())).thenReturn(true);
    when(groups.owners()).thenReturn(Map.of("9001", entity));
    when(xero.systemAccess(entity)).thenReturn(new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic", Set.of("accounting.contacts.read")));
    when(contacts.detail(any(), eq(contact))).thenReturn(new XeroContactClient.Contact(contact, "Acme Ltd", null, null, null, null, null, null));
  }
  void claim(String template, String site) { claim(template, site, false); }
  void claim(String template, String site, boolean sentBefore) {
    when(repo.claim(eq(booking), any(), any(), any())).thenReturn(Optional.of(new ScheduledJobRepository.Claim(booking, entity, request, "BREAKDOWN",
        "SR-0043-1a2b3c4d", "SR-0043", "Alex", "021 555 000", site, "No cooling", contact, tenant, "Gate code 1", template, sentBefore)));
  }
  int created() { return client.jobs(credential, 1).jobs().size(); }

  @Test void fr01_theJobCarriesTheCustomerSiteIssueNotesAndTheTypesTemplate() {
    creator.create(booking);
    var sent = ArgumentCaptor.forClass(VworkClient.NewJob.class);
    verify(client).create(eq(credential), sent.capture());
    var job = sent.getValue();
    assertThat(job.reference()).isEqualTo("SR-0043-1a2b3c4d");
    assertThat(job.templateId()).isEqualTo("1");
    assertThat(job.customer()).isEqualTo("Acme Ltd");
    assertThat(job.contactPerson()).isEqualTo("Alex");
    assertThat(job.phone()).isEqualTo("021 555 000");
    assertThat(job.siteAddress()).isEqualTo("12 Queen Street, Auckland");
    assertThat(job.description()).isEqualTo("No cooling");
    assertThat(job.notes()).contains("Gate code 1").contains("SR-0043");
    assertThat(job.groupId()).isEqualTo("9001");
    assertThat(job.assetId()).isNotNull();
    // FR-01: adding the notes must not lose the steps that carry the site address.
    assertThat(job.siteSteps()).isEqualTo(VworkJobSteps.REQUIRED);
    var order = inOrder(repo, client, recorder, hooks);
    order.verify(repo).claim(eq(booking), any(), any(), any());
    order.verify(client).findByReference(credential, "SR-0043-1a2b3c4d");
    order.verify(repo).sending(any());
    order.verify(client).create(any(), any());
    order.verify(recorder).record(eq(entity), any(), eq(NOW), any());
    order.verify(repo).succeeded(any(), any());
    order.verify(hooks).changed(request);
    verify(repo, never()).failed(any(), any(), anyBoolean());
  }
  @Test void fr01_nothingIsSentWhenTheBookingHasAJobOrAnOpenAttempt() {
    when(repo.claim(any(), any(), any(), any())).thenReturn(Optional.empty());
    creator.create(booking);
    verifyNoInteractions(connections, client, xero);
  }
  @Test void fr01_aLostResponseIsSettledByFindingTheJobNotCreatingItAgain() {
    doAnswer(call -> { call.callRealMethod(); throw new VworkFailure("VWORK_UNAVAILABLE", "timeout", 0, null); }).when(client).create(any(), any());
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_OUTCOME_UNKNOWN", true);
    assertThat(created()).isEqualTo(1);

    claim("1", "12 Queen Street, Auckland", true);
    creator.create(booking);
    verify(client, times(1)).create(any(), any());
    verify(repo).succeeded(any(), any());
    assertThat(created()).isEqualTo(1);
  }
  @Test void fr01_aJobThisBookingNeverSentIsNotAdoptedByItsReference() {
    client.create(credential, new VworkClient.NewJob("SR-0043-1a2b3c4d", "1", "Someone else's job", List.of()).withGroupId("9001"));
    clearInvocations(client);
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_REFERENCE_IN_USE", false);
    verify(repo, never()).succeeded(any(), any());
    verify(client, never()).create(any(), any());
    verifyNoInteractions(recorder);
  }
  @Test void fr01_aMissingTemplateIsReportedAndNeverReplacedByADefault() {
    claim(null, "12 Queen Street, Auckland");
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_TEMPLATE_REQUIRED", false);
    verify(client, never()).create(any(), any());
    claim("987654", "12 Queen Street, Auckland");
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_TEMPLATE_UNAVAILABLE", false);
    verify(client, never()).create(any(), any());
  }
  @Test void fr01_failuresBeforeTheCreateLeaveNothingUncertain() {
    doThrow(new VworkFailure("VWORK_UNAVAILABLE", "down", 503, null)).when(client).findByReference(any(), any());
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_UNAVAILABLE", false);
    verify(client, never()).create(any(), any());
  }
  @Test void fr01_aRefusedJobIsAFailureNotAnUnknownOutcome() {
    doThrow(new VworkFailure("VWORK_REJECTED", "bad", 422, null)).when(client).create(any(), any());
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_JOB_REJECTED", false);
  }
  @Test void fr01_theContactMustBelongToTheEntitysCurrentXeroOrganisation() {
    when(xero.systemAccess(entity)).thenReturn(new TenantAccess(entity, UUID.randomUUID(), UUID.randomUUID(), "synthetic", Set.of("accounting.contacts.read")));
    creator.create(booking);
    verify(repo).failed(booking, "BOOKING_DETAILS_REQUIRED", false);
    verifyNoInteractions(contacts);
    verify(client, never()).create(any(), any());
  }
  @Test void fr01_aJobInAnotherEntitysGroupIsNeverLinked() {
    when(groups.owners()).thenReturn(Map.of("9001", UUID.randomUUID()));
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_JOB_UNVERIFIED", true);
    verify(repo, never()).succeeded(any(), any());
    verifyNoInteractions(recorder);
  }
  @Test void fr01_theExistingJobCreationSwitchStillApplies() {
    when(jobs.available()).thenReturn(false);
    creator.create(booking);
    verify(repo).failed(booking, "VWORK_JOB_CREATION_UNAVAILABLE", false);
    verifyNoInteractions(client);
  }
}
