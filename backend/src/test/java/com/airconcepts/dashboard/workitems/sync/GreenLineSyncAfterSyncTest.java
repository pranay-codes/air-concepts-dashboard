package com.airconcepts.dashboard.workitems.sync;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.EntityService;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.xero.TenantAccess;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** SR-FR-07, SR-FR-30: a sync is followed by recalculating that entity's service requests. */
class GreenLineSyncAfterSyncTest {
  final UUID entity = UUID.randomUUID();
  final CurrentUser director = new CurrentUser(UUID.randomUUID().toString(), Role.DIRECTOR);
  final GreenLineSyncRunRepository repository = mock(GreenLineSyncRunRepository.class);
  final QuoteSync quotes = mock(QuoteSync.class);
  final XeroConnectionService connections = mock(XeroConnectionService.class);
  final AfterSync after = mock(AfterSync.class);
  final GreenLineSyncService service = new GreenLineSyncService(com.airconcepts.dashboard.security.RoleEquivalentGrants.byRole(), repository, quotes, connections, mock(EntityService.class),
      Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC));

  @BeforeEach void setUp() {
    when(connections.authorisedAccess(director, entity))
        .thenReturn(new TenantAccess(entity, UUID.randomUUID(), UUID.randomUUID(), "synthetic"));
    when(quotes.run(eq(entity), any(), any())).thenReturn(new QuoteSync.Result(0, 0, 0, 0, 0, 0, true));
    service.setAfterSync(after);
  }

  @Test void srFr30_requestsAreRecalculatedAfterTheSync() {
    service.runManual(director, entity);
    verify(after).synced(entity);
  }

  @Test void srFr30_aFailedRecalculationDoesNotFailTheSync() {
    doThrow(new IllegalStateException("database")).when(after).synced(entity);
    assertThatCode(() -> service.runManual(director, entity)).doesNotThrowAnyException();
  }
}
