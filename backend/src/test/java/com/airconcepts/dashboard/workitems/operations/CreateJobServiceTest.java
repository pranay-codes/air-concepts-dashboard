package com.airconcepts.dashboard.workitems.operations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.*;
import org.junit.jupiter.api.Test;

class CreateJobServiceTest {
  private final UUID entity=UUID.randomUUID(), item=UUID.randomUUID(), actor=UUID.randomUUID(), operation=UUID.randomUUID();
  private final CurrentUser user=new CurrentUser(actor.toString(),Role.DIRECTOR);
  private final VworkJobDraftContext contexts=mock(VworkJobDraftContext.class);
  private final VworkJobReservation reservation=mock(VworkJobReservation.class);
  private final VworkOperationCompletion completion=mock(VworkOperationCompletion.class);
  private final OperationOutcomeService outcomes=mock(OperationOutcomeService.class);
  private final VworkConnectionService connections=mock(VworkConnectionService.class);
  private final MockVworkClient client=spy(new MockVworkClient());
  private final VworkCredential credential=new VworkCredential("synthetic");
  private final VworkConnectionService.Access access=new VworkConnectionService.Access("revision",credential,client,true);
  private final VworkClient.NewJob request=new VworkClient.NewJob("J-1","1","Synthetic work",List.of(new VworkClient.ScopeLine("Install", "1")),
      "Synthetic customer","Alex","555123","Example Street","");
  private final UUID contact=UUID.fromString("6f1d2a3b-0000-4000-8000-000000000001");
  /** Every test starts with the work item's Xero contact stored; individual tests override it when needed. */
  private final org.springframework.jdbc.core.JdbcTemplate jdbc=contactOn(mock(org.springframework.jdbc.core.JdbcTemplate.class));
  private final VworkClient.NewJob sent=request.withCustomerThirdPartyId("1").withGroupId("9001")
      .withSiteSteps(VworkJobSteps.REQUIRED).withAssetId("1");
  private final CreateJobService service=new CreateJobService(reservation,completion,outcomes,connections,jdbc,contexts,false);

  private org.springframework.jdbc.core.JdbcTemplate contactOn(org.springframework.jdbc.core.JdbcTemplate lookup) {
    doReturn(List.of(contact)).when(lookup).query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(), any());
    doReturn(List.of("9001")).when(lookup).query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(entity));
    return lookup;
  }

  private void setup() {
    when(connections.systemAccess()).thenReturn(access);
    when(connections.syncAccess()).thenReturn(access);
    when(reservation.reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("J-1"),anyString(),isNull()))
        .thenReturn(new OperationReservationService.Reservation(operation,1));
  }
  @Test void glVjContact02_updatesExistingCustomerBeforeCreatingJob() {
    client.createCustomer(credential,"Synthetic customer",null,null,null,null);
    clearInvocations(client);
    setup();
    var details = new VworkContactDetails("Alex",null,"alex@example.test","021 00123",null,"PO Box 001",null,"DDI: 0009");
    var draft = request.withContactDetails(details);
    service.submit(user,entity,item,4,draft);
    var order=inOrder(client);
    order.verify(client).updateCustomer(eq(credential),eq("1"),argThat(value -> details.equals(value.contactDetails())));
    order.verify(client).create(eq(credential),argThat(value -> "1".equals(value.customerThirdPartyId()) && details.equals(value.contactDetails())));
    verify(client,never()).createCustomer(any(),any(VworkClient.NewJob.class));
  }
  @Test void glVjContact02_customerUpdateTimeoutFailsRetryablyWithoutCreatingJob() {
    client.createCustomer(credential,"Synthetic customer",null,null,null,null);
    setup();
    doThrow(new VworkFailure("VWORK_UNAVAILABLE","unavailable",0,null)).when(client).updateCustomer(any(),any(),any());
    var details = new VworkContactDetails("Alex",null,"alex@example.test",null,null,null,null,null);
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request.withContactDetails(details))).isInstanceOf(ApiFailure.class);
    verify(outcomes).markFailed(entity,item,operation,OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE,null);
    verify(client,never()).create(any(),any());
  }
  @Test void glVjContact02_createsCompleteCustomerBeforeJob() {
    setup();
    var details = new VworkContactDetails("Alex",null,"alex@example.test",null,null,null,null,null);
    service.submit(user,entity,item,4,request.withContactDetails(details));
    var order=inOrder(client);
    order.verify(client).createCustomer(eq(credential),argThat(value -> details.equals(value.contactDetails())));
    order.verify(client).create(eq(credential),argThat(value -> "1".equals(value.customerThirdPartyId()) && details.equals(value.contactDetails())));
  }
  @Test void glVjContact03_rejectsInvalidContactTextBeforeReservationOrWrite() {
    var details = new VworkContactDetails(null,null,"bad\u0001email",null,null,null,null,null);
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request.withContactDetails(details)))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("CREATE_JOB_INVALID"));
    verifyNoInteractions(reservation,client,outcomes,connections);
  }
  @Test void gl13_reservesThenCreatesAndConfirmsOneMockJob() {
    setup();
    var result=service.submit(user,entity,item,4,request);
    assertThat(result.operationId()).isEqualTo(operation);
    assertThat(result.outcome()).isEqualTo(OperationState.Result.CREATED);
    assertThat(client.jobs(credential,1).totalEntries()).isEqualTo(1);
    var order=inOrder(reservation,client,completion);
    order.verify(reservation).reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("J-1"),anyString(),isNull());
    order.verify(client).findByReference(credential,"J-1");
    order.verify(client).createCustomer(eq(credential), eq("Synthetic customer"), eq(contact.toString()), eq("Alex"), eq("555123"), eq("Example Street"));
    order.verify(client).create(credential,sent);
    order.verify(completion).complete(eq(entity),eq(item),eq(operation),eq("revision"),any(),eq(OperationState.Result.CREATED));
  }
  @Test void glVj10_usesXeroQuoteNumberAsTheVworkReferenceWhenAvailable() {
    setup();
    var quoteId=UUID.fromString("2e3e2a39-127a-4d28-99ef-1a2245bc4af0");
    when(contexts.load(user,entity,item)).thenReturn(new VworkJobDraftContext.Context(quoteId,"QU-0023","PO492",4,List.of()));
    when(reservation.reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("QU-0023"),anyString(),isNull()))
        .thenReturn(new OperationReservationService.Reservation(operation,1));

    assertThat(service.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);

    verify(client).findByReference(credential,"QU-0023");
    verify(client,never()).findByReference(credential,quoteId.toString());
    verify(client).create(eq(credential),argThat(job -> "QU-0023".equals(job.reference())));
    verify(reservation).reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("QU-0023"),anyString(),isNull());
  }
  @Test void glVj10_fallsBackToRequestReferenceWhenXeroQuoteNumberIsUnavailable() {
    setup();
    var quoteId=UUID.fromString("2e3e2a39-127a-4d28-99ef-1a2245bc4af0");
    when(contexts.load(user,entity,item)).thenReturn(new VworkJobDraftContext.Context(quoteId,null,"PO492",4,List.of()));

    assertThat(service.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);

    verify(reservation).reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("J-1"),anyString(),isNull());
    verify(client).findByReference(credential,"J-1");
    verify(client).create(eq(credential),argThat(job -> "J-1".equals(job.reference())));
  }
  @Test void glCustomer_existingNameIsUsedWithoutCreatingAnotherCustomer() {
    client.createCustomer(credential,"Synthetic customer",null,null,null,null);
    clearInvocations(client);
    setup();
    assertThat(service.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);
    verify(client,never()).createCustomer(any(),any(),any(),any(),any(),any());
    verify(client).create(credential,sent);
  }
  @Test void glCustomer_newCustomerDoesNotRequireXeroContactId() {
    doReturn(List.of()).when(jdbc).query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(), any());
    setup();
    assertThat(service.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);
    verify(client).createCustomer(eq(credential),eq("Synthetic customer"),isNull(),eq("Alex"),eq("555123"),eq("Example Street"));
    verify(client).create(credential,sent);
  }
  @Test void glCustomer_ambiguousNameDoesNotCreateCustomerOrJob() {
    doReturn(List.of(new VworkClient.Customer("1","Synthetic customer"),new VworkClient.Customer("2","SYNTHETIC CUSTOMER")))
        .when(client).customers(credential);
    setup();
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_CUSTOMER_MULTIPLE_MATCHES"));
    verify(client,never()).createCustomer(any(),any(),any(),any(),any(),any());
    verify(client,never()).create(any(),any());
  }
  @Test void glCustomer_uncertainCustomerCreationFailsRetryablyAndDoesNotCreateAJob() {
    setup();
    doThrow(new VworkFailure("VWORK_UNAVAILABLE","unavailable",0,null)).when(client).createCustomer(any(),any(),any(),any(),any(),any());
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOf(ApiFailure.class);
    verify(outcomes).markFailed(entity,item,operation,OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE,null);
    verify(client,never()).create(any(),any());
  }
  @Test void gl14_existingJobIsLinkedWithoutAnotherCreate() {
    client.create(credential,request.withGroupId("9001"));
    clearInvocations(client);
    setup();
    assertThat(service.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.LINKED_EXISTING);
    verify(client,never()).create(any(),any());
    verify(completion).complete(eq(entity),eq(item),eq(operation),eq("revision"),any(),eq(OperationState.Result.LINKED_EXISTING));
  }
  @Test void gl22_explicitRetryReservesThenChecksForDuplicatesBeforeCreating() {
    var previous=UUID.randomUUID();
    when(connections.systemAccess()).thenReturn(access);
    when(connections.syncAccess()).thenReturn(access);
    when(reservation.reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("J-1"),anyString(),eq(previous)))
        .thenReturn(new OperationReservationService.Reservation(operation,2));
    assertThat(service.retry(user,entity,item,4,request,previous).outcome()).isEqualTo(OperationState.Result.CREATED);
    var order=inOrder(reservation,client);
    order.verify(reservation).reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("J-1"),anyString(),eq(previous));
    order.verify(client).findByReference(credential,"J-1");
    order.verify(client).create(credential,sent);
  }
  @Test void gl22_unconfirmedWriteIsUnknownAndNeverAutomaticallyRetried() {
    setup();
    doThrow(new VworkFailure("VWORK_PROVIDER_FAILED","private detail",0,null)).when(client).create(any(),any());
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOf(ApiFailure.class)
        .hasMessageNotContaining("private detail");
    verify(outcomes).markUnknown(entity,item,operation);
    verify(client,times(1)).create(any(),any());
    verifyNoInteractions(completion);
  }
  @Test void gl22_providerHttpFailureIsVisibleButOutcomeRemainsUnknown() {
    setup();
    doThrow(new VworkFailure("VWORK_PROVIDER_FAILED","secret provider detail",404,null)).when(client).create(any(),any());
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOf(ApiFailure.class)
        .hasMessageContaining("404").hasMessageNotContaining("secret provider detail");
    verify(outcomes).markUnknown(entity,item,operation);
    verify(client,times(1)).create(any(),any());
  }
  @Test void gl12_jobDoesNotRequireSeparateScopeLines() {
    setup();
    var minimal = new VworkClient.NewJob("J-1","1","Synthetic work",List.of(),"Synthetic customer","Alex","555123","Example Street","");
    assertThat(service.submit(user,entity,item,4,minimal).outcome()).isEqualTo(OperationState.Result.CREATED);
  }
  @Test void glRecovery_createdJobIsNotReportedSuccessfulWhenSavingLinkFails() {
    setup();
    doThrow(new IllegalStateException("link failed")).when(completion).complete(eq(entity),eq(item),eq(operation),
        eq("revision"),any(),eq(OperationState.Result.CREATED));
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOfSatisfying(ApiFailure.class,
        error -> assertThat(error.code()).isEqualTo("EXTERNAL_OUTCOME_UNKNOWN"));
    verify(reservation).reserveGroup(eq(user),eq(entity),eq(item),eq(4),eq("revision"),eq("9001"),eq("J-1"),anyString(),isNull());
    verify(client,times(1)).create(credential,sent);
    verify(outcomes).markUnknown(entity,item,operation);
  }
  @Test void gl14_searchFailureStopsBeforeCreateAndRecordsNotApplied() {
    setup();
    doThrow(new VworkFailure("VWORK_PROVIDER_FAILED","private detail",503,null)).when(client).findByReference(any(),any());
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOf(ApiFailure.class);
    verify(outcomes).markFailed(entity,item,operation,OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE,null);
    verify(client,never()).create(any(),any());
  }
  @Test void gl26_invalidOrLiveRequestsCannotCreate() {
    assertThatThrownBy(() -> service.submit(user,entity,item,4,new VworkClient.NewJob("", "1", "Work", List.of())))
        .isInstanceOf(ApiFailure.class);
    verifyNoInteractions(reservation,completion,outcomes,connections);
  }
  @Test void glRecovery_oversizedCombinedNotesAreRejectedBeforeReservingOrCallingVwork() {
    var oversized = new VworkClient.NewJob("J-1", "1", "x".repeat(4000),
        List.of(new VworkClient.ScopeLine("y".repeat(4000), "1")),
        "Customer", "Alex", "555123", "Example Street", "extra");
    assertThatThrownBy(() -> service.submit(user,entity,item,4,oversized))
        .isInstanceOfSatisfying(ApiFailure.class, failure -> assertThat(failure.code()).isEqualTo("VWORK_JOB_DETAILS_TOO_LONG"));
    verifyNoInteractions(reservation,completion,outcomes,connections);
  }
  @Test void glTemplate02_unknownTemplateNeverReservesOrCreates() {
    setup();
    var unknown = new VworkClient.NewJob("J-1", "999", "Synthetic work", List.of(new VworkClient.ScopeLine("Install", "1")),
        "Synthetic customer", "Alex", "555123", "Example Street", "");
    assertThatThrownBy(() -> service.submit(user,entity,item,4,unknown)).isInstanceOf(ApiFailure.class);
    verifyNoInteractions(reservation,completion,outcomes);
    verify(client,never()).create(any(),any());
  }
  @Test void gl26_liveCreationIsUnavailableUntilTemplateBehaviourIsVerified() {
    var live=mock(VworkClient.class);
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_CAPABILITY_UNVERIFIED"));
    verifyNoInteractions(reservation,completion,outcomes,live);
  }
  @Test void gl26_enabledLiveCreationSendsOnlyTheStoredXeroContact() {
    setup();
    var live=mock(VworkClient.class);
    var created=new VworkClient.Job("123","J-1",null,"1",VworkClient.Status.UNASSIGNED,null,null,null);
    when(live.create(eq(credential),any())).thenReturn(created);
    stubSite(live);
    when(live.customers(credential)).thenReturn(List.of(new VworkClient.Customer("1", "Synthetic customer")));
    when(live.templates(credential)).thenReturn(List.of(new VworkClient.Template("1", "Installation")));
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    var enabled=new CreateJobService(reservation,completion,outcomes,connections,jdbc,contexts,true);
    assertThat(enabled.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);
    verify(live).create(credential,sent);
    verify(completion).complete(eq(entity),eq(item),eq(operation),eq("revision"),eq(created),eq(OperationState.Result.CREATED));
  }
  @Test void glCustomer_jobCanUseExistingCustomerWithoutXeroContactId() {
    doReturn(List.of()).when(jdbc).query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(), any());
    var live=mock(VworkClient.class);
    stubSite(live);
    setup();
    when(live.templates(credential)).thenReturn(List.of(new VworkClient.Template("1", "Installation")));
    when(live.customers(credential)).thenReturn(List.of(new VworkClient.Customer("1", "Synthetic customer")));
    when(live.create(eq(credential),any())).thenReturn(new VworkClient.Job("123","J-1",null,"1",VworkClient.Status.UNASSIGNED,null,null,null));
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    var enabled=new CreateJobService(reservation,completion,outcomes,connections,jdbc,contexts,true);
    assertThat(enabled.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);
    verify(live).create(credential,sent);
  }
  private void stubSite(VworkClient live) {
    when(live.templateSteps(credential,"1")).thenReturn(VworkJobSteps.REQUIRED);
    when(live.assets(credential)).thenReturn(List.of(new VworkClient.Asset("1","Example Street","Example Street",Set.of("9001"),null,true)));
  }
  private void verifyIssue(VworkJobIssue issue) {
    verify(jdbc).update(anyString(),issue==null?isNull():eq(issue.name()),eq(entity),eq(item));
  }
  @Test void def085_aMissingOrPostalSiteAddressNeverReservesOrCallsVwork() {
    for (String site : new String[] {"", "PO Box 9, Auckland"}) {
      var bad=new VworkClient.NewJob("J-1","1","Synthetic work",List.of(),"Synthetic customer","Alex","555123",site,"");
      assertThatThrownBy(() -> service.submit(user,entity,item,4,bad)).isInstanceOf(ApiFailure.class);
    }
    verifyNoInteractions(reservation,completion,outcomes,connections,client);
  }
  @Test void def086_theJobCarriesTheSiteAssetAndAllThreeStepAddresses() {
    setup();
    service.submit(user,entity,item,4,request);
    assertThat(client.assets(credential)).singleElement().satisfies(asset -> {
      assertThat(asset.address()).isEqualTo("Example Street");
      assertThat(asset.groupIds()).containsExactly("9001");
    });
    verify(client).create(eq(credential),argThat(job -> "1".equals(job.assetId()) && job.siteSteps().equals(VworkJobSteps.REQUIRED)
        && "Example Street".equals(job.siteAddress())));
    verifyIssue(null);
  }
  @Test void def085_anExistingSiteAssetIsReused() {
    client.addAsset(new VworkClient.Asset("77","Site","example street, New Zealand",Set.of("9001"),null,true));
    setup();
    service.submit(user,entity,item,4,request);
    verify(client,never()).createAsset(any(),any(),any(),any());
    verify(client).create(eq(credential),argThat(job -> "77".equals(job.assetId())));
  }
  @Test void def085_assetFailureCreatesNoJobAndIsRetryableWithoutDuplicates() {
    setup();
    doThrow(new VworkFailure("VWORK_UNAVAILABLE","unavailable",0,null)).when(client).createAsset(any(),any(),any(),any());
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_ASSET_FAILED"));
    verify(outcomes).markFailed(entity,item,operation,OperationOutcomeService.FailureCode.LOOKUP_UNAVAILABLE,null);
    verify(client,never()).create(any(),any());
    verifyNoInteractions(completion);
    verifyIssue(VworkJobIssue.ASSET_FAILED);
  }
  @Test void def085_aDisabledSiteAssetBlocksTheJob() {
    client.addAsset(new VworkClient.Asset("77","Example Street","Example Street",Set.of("9001"),null,false));
    setup();
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_ASSET_DISABLED"));
    verify(client,never()).create(any(),any());
  }
  @Test void def086_aTemplateWithoutEveryStepStillCreatesTheJobAndFlagsIt() {
    setup();
    doReturn(List.of("Start","en-route","Arrived On Site")).when(client).templateSteps(credential,"1");
    assertThat(service.submit(user,entity,item,4,request).outcome()).isEqualTo(OperationState.Result.CREATED);
    verify(client).create(eq(credential),argThat(job -> job.siteSteps().equals(List.of("en-route","Arrived On Site"))));
    verifyIssue(VworkJobIssue.STEP_ADDRESSES_NOT_SET);
  }
  @Test void def086_unreadableTemplateStepsStopBeforeAnyWrite() {
    setup();
    doThrow(new VworkFailure("VWORK_UNAVAILABLE","unavailable",0,null)).when(client).templateSteps(any(),any());
    assertThatThrownBy(() -> service.submit(user,entity,item,4,request)).isInstanceOfSatisfying(ApiFailure.class,
        failure -> assertThat(failure.code()).isEqualTo("VWORK_TEMPLATES_UNAVAILABLE"));
    verifyNoInteractions(reservation,completion,outcomes);
  }
  @Test void gl13_mockCreationRunsThroughRealReservationAndConfirmationServices() {
    var mirror=mock(com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository.class);
    var items=mock(com.airconcepts.dashboard.workitems.WorkItemRepository.class);
    var ops=mock(ExternalOperationRepository.class);
    var state=new com.airconcepts.dashboard.workitems.StageMachine.State(
        com.airconcepts.dashboard.workitems.WorkItemStage.TO_SCHEDULE,actor,null,null,false,Set.of());
    var settings=new com.airconcepts.dashboard.workitems.StageMachine.Settings(null,false,actor,true);
    when(mirror.lock(entity,item,"revision")).thenReturn(
        Optional.of(new com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository.Item(4,"J-1",null,state,settings)),
        Optional.of(new com.airconcepts.dashboard.workitems.sync.VworkMirrorRepository.Item(5,"J-1",null,state,settings)));
    when(mirror.groupOwners()).thenReturn(Map.of("9001",entity));
    when(items.lockActor(actor)).thenReturn(Optional.of(Role.DIRECTOR));
    when(items.lockItem(entity,item)).thenReturn(Optional.of(new com.airconcepts.dashboard.workitems.WorkItemRepository.Item(
        item,entity,com.airconcepts.dashboard.workitems.WorkItemStage.TO_SCHEDULE,actor,null,null,4)));
    when(ops.context(entity,item)).thenReturn(new ExternalOperationRepository.Context(null,null,actor));
    when(ops.latest(entity,item,ExternalOperationRepository.Kind.VWORK_CREATE_JOB)).thenReturn(Optional.empty());
    when(ops.bumpVersion(entity,item,4)).thenReturn(1);
    when(ops.lockOperation(eq(entity),eq(item),any())).thenReturn(Optional.of(new ExternalOperationRepository.Locked(
        ExternalOperationRepository.Kind.VWORK_CREATE_JOB,OperationState.Status.PENDING,"J-1")));
    when(ops.linkVwork(eq(entity),eq(item),eq(5),eq("J-1"),any())).thenReturn(1);
    when(ops.complete(eq(entity),eq(item),any(),eq(OperationState.Result.CREATED),anyString())).thenReturn(1);
    when(connections.systemAccess()).thenReturn(access);
    when(connections.syncAccess()).thenReturn(access);
    var realReservation=new VworkJobReservation(mirror,new OperationReservationService(items,ops));
    var realCompletion=new VworkOperationCompletion(mirror,ops,org.mockito.Mockito.mock(com.airconcepts.dashboard.vworkjobs.VworkJobRecorder.class));
    var realService=new CreateJobService(realReservation,realCompletion,new OperationOutcomeService(items,ops),connections,jdbc,contexts,false);
    var result=realService.submit(user,entity,item,4,request);
    assertThat(result.outcome()).isEqualTo(OperationState.Result.CREATED);
    verify(ops).insert(eq(result.operationId()),eq(entity),eq(item),eq(ExternalOperationRepository.Kind.VWORK_CREATE_JOB),eq(1),eq("J-1"),anyString(),eq(actor));
    verify(ops).complete(entity,item,result.operationId(),OperationState.Result.CREATED,"mock-000001");
  }
}
