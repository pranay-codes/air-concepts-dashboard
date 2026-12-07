package com.airconcepts.dashboard.vwork;

import java.util.List;

/** Server-only report data. */
public record VworkJobSheet(String jobId, List<Line> lines, List<Image> images) {
  public record Line(String section, String label, String value) {}
  public record Image(String section, String label, byte[] bytes) {}
  @Override public String toString() { return "VworkJobSheet[redacted]"; }
}
