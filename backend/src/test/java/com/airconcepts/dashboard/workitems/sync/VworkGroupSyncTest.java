package com.airconcepts.dashboard.workitems.sync;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.vwork.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** GL-COMPLETE-02 to GL-COMPLETE-04: one incremental, group-filtered read per entity per run. */
class VworkGroupSyncTest {
  private final UUID entity = UUID.randomUUID(), other = UUID.randomUUID(), item = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-11-30T02:00:00Z");
  private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
  private final VworkMirrorRepository repository = mock(VworkMirrorRepository.class);
  private final VworkMirrorService mirror = mock(VworkMirrorService.class);
  private final VworkClient client = mock(VworkClient.class);
  private final VworkCredential credential = new VworkCredential("synthetic");
  private final VworkConnectionService.Access access = new VworkConnectionService.Access("revision", credential, client, false);
  private final VworkSync sync = new VworkSync(repository, mirror, clock);

  private static VworkClient.Job job(String id, String reference, Set<String> groups, List<String> notes) {
    return new VworkClient.Job(id, reference, null, null, VworkClient.Status.COMPLETED, "Worker", null,
        Instant.parse("2026-11-30T01:00:00Z"), groups, notes);
  }
  private static VworkClient.Page page(int number, int total, VworkClient.Job... jobs) {
    return new VworkClient.Page(List.of(jobs), number, 200, total, jobs.length);
  }

  @Test void gl_complete_03_readsChangesSinceCursorWithOverlapAndAdvancesAfterSuccess() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity, "201", other));
    when(repository.cursor(entity)).thenReturn(Optional.of(Instant.parse("2026-11-30T01:00:00Z")));
    when(client.updatedSince(any(), any(), any(), anyInt())).thenReturn(page(1, 1));
    sync.run(entity, () -> access);
    verify(client).updatedSince(credential, Set.of("101"), Instant.parse("2026-11-30T00:55:00Z"), 1);
    verify(repository).saveCursor(entity, now);
    verify(client, never()).job(any(), any());
  }

  @Test void gl_complete_03_firstRunLooksBackThirtyDays() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), anyInt())).thenReturn(page(1, 1));
    sync.run(entity, () -> access);
    verify(client).updatedSince(credential, Set.of("101"), now.minus(Duration.ofDays(30)), 1);
  }

  @Test void gl_complete_04_updatesLinkedItemAndLinksByReference() {
    var linked = job("1", null, Set.of("101"), List.of());
    var manual = job("2", null, Set.of("101"), List.of("Ref: QU-7"));
    var second = UUID.randomUUID();
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), eq(1))).thenReturn(page(1, 2, linked));
    when(client.updatedSince(any(), any(), any(), eq(2))).thenReturn(page(2, 2, manual, linked));
    when(repository.openItemForJob(entity, "1")).thenReturn(Optional.of(item));
    when(repository.openItemForJob(entity, "2")).thenReturn(Optional.empty());
    when(repository.linkedJobs()).thenReturn(Set.of("1"));
    when(repository.unlinkedOpenItems(entity)).thenReturn(List.of(new VworkJobMatcher.OpenItem(second, "QU-7")));
    var result = sync.run(entity, () -> access);
    // GL-VJ-02: an already linked quote is not rewritten; its job's status lives on the vWork jobs record.
    verify(mirror, never()).apply(entity, item, "revision", linked);
    verify(mirror).apply(entity, second, "revision", manual);
    assertThat(result).isEqualTo(new VworkSync.Result(2, 1, 0));
    verify(repository).saveCursor(entity, now);
  }

  @Test void fr01_aBookingsJobIsNotLinkedToAQuoteWithTheSameRequestNumber() {
    var booked = job("2", "SR-0021", Set.of("101"), List.of("Service request SR-0021"));
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), anyInt())).thenReturn(page(1, 1, booked));
    when(repository.openItemForJob(entity, "2")).thenReturn(Optional.empty());
    when(repository.linkedJobs()).thenReturn(Set.of());
    when(repository.unlinkedOpenItems(entity)).thenReturn(List.of(new VworkJobMatcher.OpenItem(item, "SR-0021")));
    when(repository.bookedJob(entity, "2", "SR-0021")).thenReturn(true);
    assertThat(sync.run(entity, () -> access)).isEqualTo(new VworkSync.Result(0, 0, 1));
    verify(mirror, never()).apply(any(), any(), any(), any());
  }

  @Test void gl_complete_02_neverAppliesAJobOwnedByAnotherEntityOrMixedGroups() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity, "201", other));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), anyInt())).thenReturn(page(1, 1,
        job("1", "QU-1", Set.of("101", "201"), List.of()), job("2", "QU-2", Set.of("201"), List.of())));
    var result = sync.run(entity, () -> access);
    verifyNoInteractions(mirror);
    verify(repository, never()).openItemForJob(any(), any());
    assertThat(result.ignored()).isEqualTo(2);
  }

  @Test void gl_complete_04_unmatchedOrAmbiguousReferencesAreIgnored() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), anyInt())).thenReturn(page(1, 1,
        job("1", null, Set.of("101"), List.of("Ref: QU-1 and QU-2")), job("2", "QU-9", Set.of("101"), List.of())));
    when(repository.openItemForJob(any(), any())).thenReturn(Optional.empty());
    when(repository.linkedJobs()).thenReturn(Set.of());
    when(repository.unlinkedOpenItems(entity)).thenReturn(List.of(
        new VworkJobMatcher.OpenItem(UUID.randomUUID(), "QU-1"), new VworkJobMatcher.OpenItem(UUID.randomUUID(), "QU-2")));
    var result = sync.run(entity, () -> access);
    verifyNoInteractions(mirror);
    assertThat(result).isEqualTo(new VworkSync.Result(0, 0, 2));
  }

  @Test void gl_complete_03_failedRunLeavesCursorUnchanged() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), eq(1))).thenReturn(page(1, 2));
    when(client.updatedSince(any(), any(), any(), eq(2))).thenThrow(new VworkFailure("VWORK_RATE_LIMITED", "Limited", 429, 60));
    assertThatThrownBy(() -> sync.run(entity, () -> access)).isInstanceOf(VworkFailure.class);
    verify(repository, never()).saveCursor(any(), any());
  }

  @Test void gl_complete_03_tooManyChangesStopsWithoutAdvancing() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(client.updatedSince(any(), any(), any(), anyInt())).thenReturn(page(1, 26));
    assertThatThrownBy(() -> sync.run(entity, () -> access))
        .isInstanceOfSatisfying(com.airconcepts.dashboard.web.ApiFailure.class,
            failure -> assertThat(failure.code()).isEqualTo("VWORK_SYNC_TOO_MANY_CHANGES"));
    verify(repository, never()).saveCursor(any(), any());
  }

  /** The real client, answering as the account does: per_page is the number of jobs on the page. */
  private VworkConnectionService.Access liveAccess(List<String> replies) {
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    var live = new VworkLiveClient((uri, headers) -> new VworkLiveClient.Response(200, Map.of(),
        replies.get(calls.getAndIncrement()).getBytes(java.nio.charset.StandardCharsets.UTF_8)), clock);
    return new VworkConnectionService.Access("revision", credential, live, false);
  }
  private static String reply(int page, int perPage, int totalPages, int totalEntries, String body) {
    return "<jobs current_page=\"" + page + "\" per_page=\"" + perPage + "\" total_pages=\"" + totalPages
        + "\" total_entries=\"" + totalEntries + "\">" + body + "</jobs>";
  }

  @Test void gl_vj_04_readsEveryPageWhenVworkReturnsFewerJobsPerPage() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    when(repository.openItemForJob(any(), any())).thenReturn(Optional.of(item));
    var live = liveAccess(List.of(
        reply(1, 1, 2, 2, "<job><id>1</id><status>assigned</status><group_ids>101</group_ids></job>"),
        reply(2, 1, 2, 2, "<job><id>2</id><status>assigned</status><group_ids>101</group_ids></job>")));
    assertThat(sync.run(entity, () -> live)).isEqualTo(new VworkSync.Result(2, 0, 0));
    verify(repository).saveCursor(entity, now);
  }

  @Test void gl_vj_04_aRunWithNoChangedJobsSucceeds() {
    when(repository.groupOwners()).thenReturn(Map.of("101", entity));
    when(repository.cursor(entity)).thenReturn(Optional.empty());
    var live = liveAccess(List.of(reply(1, 0, 0, 0, "")));
    assertThat(sync.run(entity, () -> live)).isEqualTo(new VworkSync.Result(0, 0, 0));
    verify(repository).saveCursor(entity, now);
  }

  @Test void gl_complete_02_entityWithoutGroupsKeepsTheExistingPerJobSync() {
    when(repository.groupOwners()).thenReturn(Map.of("201", other));
    sync.run(entity, () -> access);
    verify(client, never()).updatedSince(any(), any(), any(), anyInt());
    verify(repository).candidates(entity);
    verify(repository, never()).saveCursor(any(), any());
  }
}
