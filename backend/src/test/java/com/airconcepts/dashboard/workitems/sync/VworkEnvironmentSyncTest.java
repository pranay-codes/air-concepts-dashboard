package com.airconcepts.dashboard.workitems.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.*;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.Test;

/** ENV-VWORK-01: sync records and links only the jobs of its own environment. */
class VworkEnvironmentSyncTest {
  private final UUID entity = UUID.randomUUID(), item = UUID.randomUUID();
  private final VworkMirrorRepository repository = mock(VworkMirrorRepository.class);
  private final VworkMirrorService mirror = mock(VworkMirrorService.class);
  private final VworkJobSink sink = mock(VworkJobSink.class);

  private List<String> syncedBy(VworkEnvironment environment) {
    var vwork = new MockVworkClient(environment);
    // The same quote number typed on both jobs; only the note marker tells them apart.
    vwork.manualJob(Set.of("9001"), List.of("Ref QU-7"));
    vwork.manualJob(Set.of("9001"), List.of(VworkEnvironment.MARKER + "\nRef QU-7"));
    var access = new VworkConnectionService.Access("r1", new VworkCredential("synthetic"), vwork, true);
    when(repository.groupOwners()).thenReturn(Map.of("9001", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(repository.openItemForJob(any(), any())).thenReturn(Optional.empty());
    when(repository.unlinkedOpenItems(entity)).thenReturn(List.of(new VworkJobMatcher.OpenItem(item, "QU-7")));
    when(sink.backfillFrom(any(), any())).thenReturn(Optional.empty());
    new VworkSync(repository, mirror, Clock.systemUTC(), sink).run(entity, () -> access);
    var observed = org.mockito.ArgumentCaptor.forClass(VworkClient.Job.class);
    verify(sink).observe(eq(entity), observed.capture(), any(), any());
    var linked = org.mockito.ArgumentCaptor.forClass(VworkClient.Job.class);
    verify(mirror).apply(eq(entity), eq(item), eq("r1"), linked.capture());
    assertThat(linked.getValue()).isEqualTo(observed.getValue());
    return observed.getValue().notes();
  }

  @Test void envVwork01_liveRecordsAndLinksOnlyTheUnmarkedJob() {
    assertThat(syncedBy(VworkEnvironment.LIVE)).containsExactly("Ref QU-7");
  }

  @Test void envVwork01_testRecordsAndLinksOnlyTheMarkedJob() {
    assertThat(syncedBy(VworkEnvironment.TEST)).containsExactly(VworkEnvironment.MARKER + "\nRef QU-7");
  }
}
