package com.airconcepts.dashboard.vwork;

import java.util.List;

/** Server-only report data. */
public record VworkJobSheet(String jobId, List<Line> lines, List<Image> images, List<Field> details) {
  public VworkJobSheet(String jobId, List<Line> lines, List<Image> images) {
    this(jobId, lines, images, List.of());
  }
  public record Field(String label, String value, Image image) {}
  public record Line(String section, String label, String value) {}
  public record Image(String section, String label, byte[] bytes) {}
  @Override public String toString() { return "VworkJobSheet[redacted]"; }
}
