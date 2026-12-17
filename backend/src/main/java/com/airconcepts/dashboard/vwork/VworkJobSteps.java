package com.airconcepts.dashboard.vwork;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** DEF-086: the template steps that take the site address, matched on the template's own step names. */
public final class VworkJobSteps {
  public static final List<String> REQUIRED = List.of("En Route", "Arrived on Site", "Completed Job");
  public record Match(List<String> found, List<String> missing) {}
  private VworkJobSteps() {}

  public static Match match(List<String> templateSteps) {
    var found = new ArrayList<String>();
    var missing = new ArrayList<String>();
    for (String wanted : REQUIRED)
      templateSteps.stream().filter(step -> key(step).equals(key(wanted))).findFirst()
          .ifPresentOrElse(found::add, () -> missing.add(wanted));
    return new Match(List.copyOf(found), List.copyOf(missing));
  }
  private static String key(String name) { return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }
}
