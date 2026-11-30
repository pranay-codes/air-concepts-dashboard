package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

/** GL-COMPLETE-02 and GL-COMPLETE-04: group ownership and reference matching never guess. */
class VworkGroupMatchingTest {
  private final UUID entity = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private final UUID other = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private final Map<String, UUID> owners = Map.of("101", entity, "102", entity, "201", other);
  private final UUID itemA = UUID.randomUUID(), itemB = UUID.randomUUID();

  private static VworkClient.Job job(String reference, Set<String> groups, List<String> notes) {
    return new VworkClient.Job("9", reference, null, null, VworkClient.Status.COMPLETED, null, null, null, groups, notes);
  }

  @Test void gl_complete_02_ownerIsTheSingleEntityOfItsMappedGroups() {
    assertThat(VworkJobMatcher.ownerOf(Set.of("101", "102"), owners)).isEqualTo(new VworkJobMatcher.Ownership(VworkJobMatcher.Owner.OWNED, entity));
    assertThat(VworkJobMatcher.ownerOf(Set.of("101", "999"), owners).entity()).isEqualTo(entity);
  }

  @Test void gl_complete_02_unmappedOrMixedGroupsHaveNoOwner() {
    assertThat(VworkJobMatcher.ownerOf(Set.of(), owners).owner()).isEqualTo(VworkJobMatcher.Owner.UNMAPPED);
    assertThat(VworkJobMatcher.ownerOf(Set.of("999"), owners).owner()).isEqualTo(VworkJobMatcher.Owner.UNMAPPED);
    var mixed = VworkJobMatcher.ownerOf(Set.of("101", "201"), owners);
    assertThat(mixed.owner()).isEqualTo(VworkJobMatcher.Owner.AMBIGUOUS);
    assertThat(mixed.entity()).isNull();
  }

  @Test void gl_complete_04_matchesByThirdPartyIdCaseInsensitively() {
    var open = List.of(new VworkJobMatcher.OpenItem(itemA, "QU-0123"), new VworkJobMatcher.OpenItem(itemB, "QU-0456"));
    var result = VworkJobMatcher.matchItem(job(" qu-0123 ", Set.of("101"), List.of()), open);
    assertThat(result).isEqualTo(new VworkJobMatcher.ItemMatch(VworkJobMatcher.Outcome.MATCH, itemA));
  }

  @Test void gl_complete_04_matchesManualJobByReferenceInANote() {
    var open = List.of(new VworkJobMatcher.OpenItem(itemA, "QU-0123"), new VworkJobMatcher.OpenItem(itemB, "QU-0456"));
    var result = VworkJobMatcher.matchItem(job(null, Set.of("101"), List.of("Customer called", "Ref: qu-0456, gate code 12")), open);
    assertThat(result).isEqualTo(new VworkJobMatcher.ItemMatch(VworkJobMatcher.Outcome.MATCH, itemB));
  }

  @Test void gl_complete_04_noteReferenceMustBeAWholeWord() {
    var open = List.of(new VworkJobMatcher.OpenItem(itemA, "QU-0123"));
    assertThat(VworkJobMatcher.matchItem(job(null, Set.of("101"), List.of("Ref: QU-01234")), open).outcome())
        .isEqualTo(VworkJobMatcher.Outcome.NO_MATCH);
    assertThat(VworkJobMatcher.matchItem(job(null, Set.of("101"), List.of("XQU-0123")), open).outcome())
        .isEqualTo(VworkJobMatcher.Outcome.NO_MATCH);
  }

  @Test void gl_complete_04_notesNamingTwoQuotesAreAmbiguous() {
    var open = List.of(new VworkJobMatcher.OpenItem(itemA, "QU-0123"), new VworkJobMatcher.OpenItem(itemB, "QU-0456"));
    var result = VworkJobMatcher.matchItem(job(null, Set.of("101"), List.of("Ref: QU-0123", "Was QU-0456")), open);
    assertThat(result.outcome()).isEqualTo(VworkJobMatcher.Outcome.AMBIGUOUS);
    assertThat(result.itemId()).isNull();
  }

  @Test void gl_complete_04_duplicateItemReferencesAreAmbiguous() {
    var open = List.of(new VworkJobMatcher.OpenItem(itemA, "QU-0123"), new VworkJobMatcher.OpenItem(itemB, "qu-0123"));
    assertThat(VworkJobMatcher.matchItem(job("QU-0123", Set.of("101"), List.of()), open).outcome())
        .isEqualTo(VworkJobMatcher.Outcome.AMBIGUOUS);
  }

  @Test void gl_complete_04_thirdPartyIdWinsOverNotes() {
    var open = List.of(new VworkJobMatcher.OpenItem(itemA, "QU-0123"), new VworkJobMatcher.OpenItem(itemB, "QU-0456"));
    var result = VworkJobMatcher.matchItem(job("QU-0123", Set.of("101"), List.of("Ref: QU-0456")), open);
    assertThat(result.itemId()).isEqualTo(itemA);
  }

  @Test void gl_complete_04_referenceMatchesChecksThirdPartyIdThenNotes() {
    assertThat(VworkJobMatcher.referenceMatches("QU-0123", job("qu-0123", Set.of(), List.of()))).isTrue();
    assertThat(VworkJobMatcher.referenceMatches("QU-0123", job(null, Set.of(), List.of("Ref: QU-0123")))).isTrue();
    assertThat(VworkJobMatcher.referenceMatches("QU-0123", job("QU-9", Set.of(), List.of("QU-01234")))).isFalse();
    assertThat(VworkJobMatcher.referenceMatches(" ", job(" ", Set.of(), List.of(" ")))).isFalse();
  }
}
