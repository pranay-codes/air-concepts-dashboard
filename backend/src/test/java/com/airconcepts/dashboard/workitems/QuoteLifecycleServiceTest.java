package com.airconcepts.dashboard.workitems;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.servicerequests.ServiceRequestRefresher;
import com.airconcepts.dashboard.web.ApiFailure;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

class QuoteLifecycleServiceTest {
  private final WorkItemRepository repository = mock(WorkItemRepository.class);
  private final WorkItemReadService reads = mock(WorkItemReadService.class);
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final QuoteLifecycleService lifecycle = new QuoteLifecycleService(repository, reads, jdbc, Clock.systemUTC(), mock(ServiceRequestRefresher.class));
  private final UUID entity = UUID.randomUUID(), item = UUID.randomUUID(), actor = UUID.randomUUID();

  @Test void quoteUer02_nonOwnerCannotArchive() {
    when(repository.lockActor(actor)).thenReturn(Optional.of(Role.STANDARD_USER));
    when(repository.lockItemIncludingArchived(entity, item)).thenReturn(Optional.of(
        new WorkItemRepository.Item(item, entity, WorkItemStage.QUOTED, UUID.randomUUID(), null, null, 2)));
    assertThatThrownBy(() -> lifecycle.setArchived(new CurrentUser(actor.toString(), Role.STANDARD_USER), entity, item, 2, true))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(jdbc);
  }

  @Test void quoteUer02_staleVersionCannotArchive() {
    when(repository.lockActor(actor)).thenReturn(Optional.of(Role.DIRECTOR));
    when(repository.lockItemIncludingArchived(entity, item)).thenReturn(Optional.of(
        new WorkItemRepository.Item(item, entity, WorkItemStage.QUOTED, null, null, null, 3)));
    assertThatThrownBy(() -> lifecycle.setArchived(new CurrentUser(actor.toString(), Role.DIRECTOR), entity, item, 2, true))
        .isInstanceOf(ApiFailure.class);
    verifyNoInteractions(jdbc);
  }

  @Test void quoteUer02_ineligibleQuoteCannotArchive() {
    when(repository.lockActor(actor)).thenReturn(Optional.of(Role.DIRECTOR));
    when(repository.lockItemIncludingArchived(entity, item)).thenReturn(Optional.of(
        new WorkItemRepository.Item(item, entity, WorkItemStage.QUOTED, null, null, null, 2)));
    when(jdbc.update(anyString(), any(), any(), any(), any())).thenReturn(0);
    assertThatThrownBy(() -> lifecycle.setArchived(new CurrentUser(actor.toString(), Role.DIRECTOR), entity, item, 2, true))
        .isInstanceOf(ApiFailure.class);
    verify(repository, never()).auditEdit(any(), any(), any(), any(), any(), any());
  }
}
