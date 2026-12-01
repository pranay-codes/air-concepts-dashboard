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

class VworkOperationReconcilerTest {
  private final UUID entity=UUID.randomUUID(), item=UUID.randomUUID(), operation=UUID.randomUUID();
  private final CurrentUser user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);
  private final VworkOperationLookupContext contexts=mock(VworkOperationLookupContext.class);
  private final VworkOperationLookupCommit commit=mock(VworkOperationLookupCommit.class);
  private final VworkConnectionService connections=mock(VworkConnectionService.class);
  private final MockVworkClient client=new MockVworkClient();
  private final VworkCredential credential=new VworkCredential("synthetic");
  private final VworkConnectionService.Access access=new VworkConnectionService.Access("revision",credential,client,true);
  private final VworkOperationReconciler service=new VworkOperationReconciler(contexts,commit,connections);

  private void setup() {
    when(contexts.load(user,entity,item,operation)).thenReturn(new VworkOperationLookupContext.Lookup("J-1"));
    when(connections.systemAccess()).thenReturn(access);
    when(connections.syncAccess()).thenReturn(access);
  }
  @Test void gl22_foundJobIsLinkedWithoutAnotherWrite() {
    setup();
    var job=client.create(credential,new VworkClient.NewJob("J-1","template-a","Synthetic",List.of(new VworkClient.ScopeLine("Work","1"))));
    assertThat(service.lookup(user,entity,item,operation)).isEqualTo(OperationState.Result.LINKED_EXISTING);
    verify(commit).link(user,entity,item,operation,"revision",job);
    assertThat(client.jobs(credential,1).totalEntries()).isEqualTo(1);
  }
  @Test void gl22_completeEmptyMockSearchMarksNotFound() {
    setup();
    assertThat(service.lookup(user,entity,item,operation)).isEqualTo(OperationState.Result.NOT_FOUND);
    verify(commit).notFound(user,entity,item,operation,"revision");
  }
  @Test void gl22_unverifiedSearchNeverClaimsNotFound() {
    setup();
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,client,false));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,client,false));
    assertThatThrownBy(() -> service.lookup(user,entity,item,operation)).isInstanceOfSatisfying(ApiFailure.class,
        error -> assertThat(error.code()).isEqualTo("VWORK_SEARCH_UNVERIFIED"));
    verifyNoInteractions(commit);
  }
  @Test void gl06_deniedActorNeverReadsProvider() {
    when(contexts.load(user,entity,item,operation)).thenThrow(new org.springframework.security.access.AccessDeniedException("Denied"));
    assertThatThrownBy(() -> service.lookup(user,entity,item,operation)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    verifyNoInteractions(connections,commit);
  }
  @Test void glRecovery_liveLookupLinksConfirmedMatchWithoutWritingToVwork() {
    setup();
    var live=mock(VworkClient.class);
    var liveAccess=new VworkConnectionService.Access("revision",credential,live,false);
    var job=new VworkClient.Job("123","J-1",null,"Template",VworkClient.Status.UNASSIGNED,null,null,null);
    when(connections.systemAccess()).thenReturn(liveAccess);
    when(connections.syncAccess()).thenReturn(liveAccess);
    when(live.findByReference(credential,"J-1")).thenReturn(List.of(job));
    assertThat(service.lookup(user,entity,item,operation)).isEqualTo(OperationState.Result.LINKED_EXISTING);
    verify(commit).link(user,entity,item,operation,"revision",job);
    verify(live,never()).create(any(),any());
    verify(commit,never()).notFound(any(),any(),any(),any(),any());
  }
  @Test void glRecovery_liveNegativeRemainsUnresolvedAndDoesNotPermitRetry() {
    setup();
    var live=mock(VworkClient.class);
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("revision",credential,live,false));
    when(live.findByReference(credential,"J-1")).thenReturn(List.of());
    assertThatThrownBy(() -> service.lookup(user,entity,item,operation)).isInstanceOfSatisfying(ApiFailure.class,
        error -> assertThat(error.code()).isEqualTo("VWORK_SEARCH_UNVERIFIED"));
    verifyNoInteractions(commit);
    verify(live,never()).create(any(),any());
  }
  @Test void glRecovery_recordsProviderRateLimitWithoutChangingOperation() {
    setup();
    var live=mock(VworkClient.class);
    var liveAccess=new VworkConnectionService.Access("revision",credential,live,false);
    when(connections.syncAccess()).thenReturn(liveAccess);
    var limited=new VworkFailure("VWORK_RATE_LIMITED","limited",429,60);
    when(live.findByReference(credential,"J-1")).thenThrow(limited);
    assertThatThrownBy(() -> service.lookup(user,entity,item,operation)).isInstanceOf(ApiFailure.class);
    verify(connections).recordRateLimit(liveAccess,limited);
    verifyNoInteractions(commit);
  }
}
