package com.airconcepts.dashboard.workitems.operations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.vwork.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class VworkJobTemplatesServiceTest {
  @Test void glTemplate01_rateLimitIsRecordedAndProviderDetailsAreHidden() {
    var contexts = mock(VworkJobDraftContext.class);
    var connections = mock(VworkConnectionService.class);
    var provider = mock(VworkClient.class);
    var user = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);
    var entity = UUID.randomUUID(); var item = UUID.randomUUID();
    var credential = new VworkCredential("synthetic");
    var access = new VworkConnectionService.Access("one",credential,provider,false);
    var failure = new VworkFailure("VWORK_RATE_LIMITED","private provider detail",429,60);
    when(connections.syncAccess()).thenReturn(access);
    when(provider.templates(credential)).thenThrow(failure);
    assertThatThrownBy(() -> new VworkJobTemplatesService(contexts,connections).list(user,entity,item))
        .isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class).hasMessageNotContaining("private provider detail");
    verify(connections).recordRateLimit(access,failure);
  }
  @Test void glTemplate01_denialPreventsProviderAccess() {
    var contexts = mock(VworkJobDraftContext.class);
    var connections = mock(VworkConnectionService.class);
    var user = new CurrentUser(UUID.randomUUID().toString(), Role.STANDARD_USER);
    var entity = UUID.randomUUID(); var item = UUID.randomUUID();
    when(contexts.load(user, entity, item)).thenThrow(new AccessDeniedException("Denied"));
    assertThatThrownBy(() -> new VworkJobTemplatesService(contexts, connections).list(user, entity, item))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(connections);
  }
  @Test void glTemplate01_changedConnectionDiscardsTemplates() {
    var contexts = mock(VworkJobDraftContext.class);
    var connections = mock(VworkConnectionService.class);
    var provider = mock(VworkClient.class);
    var user = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);
    var entity = UUID.randomUUID(); var item = UUID.randomUUID();
    var context = new VworkJobDraftContext.Context(UUID.randomUUID(), "Q-1", "J-1", 1, List.of());
    var credential = new VworkCredential("synthetic");
    when(contexts.load(user,entity,item)).thenReturn(context);
    when(connections.syncAccess()).thenReturn(new VworkConnectionService.Access("one",credential,provider,false),
        new VworkConnectionService.Access("two",credential,provider,false));
    when(provider.templates(credential)).thenReturn(List.of(new VworkClient.Template("1","Installation")));
    assertThatThrownBy(() -> new VworkJobTemplatesService(contexts,connections).list(user,entity,item))
        .isInstanceOf(com.airconcepts.dashboard.web.ApiFailure.class);
  }
}
