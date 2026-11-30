package com.airconcepts.dashboard.vwork;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Decides whether a complete reference lookup has one safely linkable result. */
public final class VworkJobMatcher {
  private VworkJobMatcher() {}

  public enum Outcome {
    MATCH, NO_MATCH, INVALID_REFERENCE, INVALID_RESPONSE, AMBIGUOUS,
    UNVERIFIED, UNMAPPED_TEMPLATE, OTHER_ENTITY, ALREADY_LINKED
  }

  /** Only MATCH contains a job. NO_MATCH is safe to use only with a proven complete lookup. */
  public record Result(Outcome outcome, VworkClient.Job job) {}

  public static Result match(UUID entity, String reference, List<VworkClient.Job> candidates,
      Map<String, UUID> verifiedTemplates, Set<String> linkedJobIds) {
    Objects.requireNonNull(entity, "entity");
    Objects.requireNonNull(candidates, "candidates");
    Objects.requireNonNull(verifiedTemplates, "verifiedTemplates");
    Objects.requireNonNull(linkedJobIds, "linkedJobIds");
    if (reference == null || reference.isBlank() || reference.strip().length() > 255)
      return result(Outcome.INVALID_REFERENCE);
    String expected = reference.strip();
    for (var job : candidates) {
      if (job == null || job.id() == null || job.id().isBlank() || job.reference() == null
          || !expected.equalsIgnoreCase(job.reference().strip())) return result(Outcome.INVALID_RESPONSE);
    }
    if (candidates.isEmpty()) return result(Outcome.NO_MATCH);
    if (candidates.size() != 1) return result(Outcome.AMBIGUOUS);
    var job = candidates.getFirst();
    if (linkedJobIds.contains(job.id())) return result(Outcome.ALREADY_LINKED);
    if (job.templateId() == null || job.templateId().isBlank()) return result(Outcome.UNVERIFIED);
    var owner = verifiedTemplates.get(job.templateId());
    if (owner == null) return result(Outcome.UNMAPPED_TEMPLATE);
    if (!entity.equals(owner)) return result(Outcome.OTHER_ENTITY);
    return new Result(Outcome.MATCH, job);
  }

  private static Result result(Outcome outcome) { return new Result(outcome, null); }

  /** GL-COMPLETE-02: a job's owner is the single entity its mapped groups belong to. */
  public enum Owner { OWNED, UNMAPPED, AMBIGUOUS }
  public record Ownership(Owner owner, UUID entity) {}
  /** An open work item without a vWork job, identified by its Job ID (the quote reference). */
  public record OpenItem(UUID id, String reference) {}
  /** Only MATCH carries an item. */
  public record ItemMatch(Outcome outcome, UUID itemId) {}

  public static Ownership ownerOf(Set<String> groupIds, Map<String, UUID> groupOwners) {
    Objects.requireNonNull(groupOwners, "groupOwners");
    var owners = new HashSet<UUID>();
    if (groupIds != null) for (var group : groupIds) {
      var owner = groupOwners.get(group);
      if (owner != null) owners.add(owner);
    }
    if (owners.isEmpty()) return new Ownership(Owner.UNMAPPED, null);
    if (owners.size() > 1) return new Ownership(Owner.AMBIGUOUS, null);
    return new Ownership(Owner.OWNED, owners.iterator().next());
  }

  /**
   * GL-COMPLETE-04: the third-party ID is checked first. Otherwise exactly one item's reference must appear as a whole
   * word in the notes. Two candidates at either stage are ambiguous and nothing is linked.
   */
  public static ItemMatch matchItem(VworkClient.Job job, List<OpenItem> open) {
    Objects.requireNonNull(job, "job");
    Objects.requireNonNull(open, "open");
    var byThirdParty = open.stream().filter(item -> sameReference(item.reference(), job.reference())).toList();
    if (byThirdParty.size() == 1) return new ItemMatch(Outcome.MATCH, byThirdParty.getFirst().id());
    if (byThirdParty.size() > 1) return new ItemMatch(Outcome.AMBIGUOUS, null);
    var byNote = open.stream().filter(item -> inNotes(item.reference(), job.notes())).toList();
    if (byNote.size() == 1) return new ItemMatch(Outcome.MATCH, byNote.getFirst().id());
    return new ItemMatch(byNote.isEmpty() ? Outcome.NO_MATCH : Outcome.AMBIGUOUS, null);
  }

  /** Re-checked inside the locked mirror transaction before a job is linked to an item. */
  public static boolean referenceMatches(String reference, VworkClient.Job job) {
    return job != null && (sameReference(reference, job.reference()) || inNotes(reference, job.notes()));
  }

  private static boolean sameReference(String expected, String actual) {
    return valid(expected) && actual != null && expected.strip().equalsIgnoreCase(actual.strip());
  }

  private static boolean inNotes(String reference, List<String> notes) {
    if (!valid(reference) || notes == null) return false;
    var word = java.util.regex.Pattern.compile("(?<![\\p{Alnum}])" + java.util.regex.Pattern.quote(reference.strip()) + "(?![\\p{Alnum}])",
        java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
    return notes.stream().anyMatch(note -> note != null && word.matcher(note).find());
  }

  private static boolean valid(String reference) {
    return reference != null && !reference.isBlank() && reference.strip().length() <= 255;
  }
}
