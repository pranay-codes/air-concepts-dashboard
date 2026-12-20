package com.airconcepts.dashboard.vwork;

import java.util.Locale;

/**
 * ENV-VWORK-01: Test and Live share one vWork account and group, so each acts only on its own jobs. Test marks every job
 * it creates with a note and a third-party ID prefix; Live ignores those, and Test ignores everything else.
 */
public enum VworkEnvironment {
  TEST, LIVE,
  /** No setting: only the in-memory mock may run like this, and nothing is marked or ignored. */
  UNSEPARATED;

  private static final String TAG = "[TEST ENVIRONMENT JOB]";
  /** The first line of the note on every job Test creates. */
  public static final String MARKER = TAG + " Do not action.";
  /** Keeps a Test quote number from colliding with the same Live quote number in vWork. */
  static final String PREFIX = "TEST-";

  public static VworkEnvironment parse(String value) {
    if (value == null || value.isBlank()) return UNSEPARATED;
    if (value.equals("test")) return TEST;
    if (value.equals("live")) return LIVE;
    throw new IllegalStateException("VWORK_ENVIRONMENT (dashboard.vwork.environment) must be test or live.");
  }

  /** Whether this job belongs to the other environment, so it must not be recorded, linked or written to. */
  public boolean ignores(VworkClient.Job job) {
    if (this == UNSEPARATED) return false;
    boolean marked = job.notes().stream().anyMatch(note -> note != null && note.strip().startsWith(TAG));
    // Live also checks the prefix, in case someone removes the note in vWork.
    return this == TEST ? !marked : marked || prefixed(job.reference());
  }

  /** The third-party ID vWork holds for this quote number. */
  String outbound(String reference) { return this == TEST ? PREFIX + reference : reference; }

  /** The quote number behind a third-party ID read from vWork. */
  String inbound(String reference) {
    return this == TEST && prefixed(reference) ? reference.substring(PREFIX.length()) : reference;
  }

  private static boolean prefixed(String reference) {
    return reference != null && reference.toUpperCase(Locale.ROOT).startsWith(PREFIX);
  }
}
