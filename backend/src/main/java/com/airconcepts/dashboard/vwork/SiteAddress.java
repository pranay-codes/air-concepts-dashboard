package com.airconcepts.dashboard.vwork;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** DEF-085: the physical site a job is done at, and the key that says two spellings are the same site. */
public final class SiteAddress {
  public static final String INVALID = "Enter the physical site address (not a PO Box or Private Bag).";
  private static final Pattern POSTAL_ONLY =
      Pattern.compile("\\b(p\\.?\\s*o\\.?\\s*box|post\\s+office\\s+box|private\\s+bag)\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern UNIT = Pattern.compile("\\b(?:unit|flat|apt|apartment)\\s*([0-9]+[a-z]?)\\s*[, ]\\s*(?=[0-9])");
  private static final Map<String, String> WORDS = Map.ofEntries(Map.entry("st", "street"), Map.entry("rd", "road"),
      Map.entry("ave", "avenue"), Map.entry("av", "avenue"), Map.entry("dr", "drive"), Map.entry("cres", "crescent"),
      Map.entry("cr", "crescent"), Map.entry("pl", "place"), Map.entry("tce", "terrace"), Map.entry("ct", "court"),
      Map.entry("ln", "lane"), Map.entry("hwy", "highway"), Map.entry("mt", "mount"), Map.entry("pde", "parade"),
      Map.entry("blvd", "boulevard"), Map.entry("cl", "close"), Map.entry("sq", "square"), Map.entry("gr", "grove"));
  private SiteAddress() {}

  public static boolean valid(String value) {
    if (value == null) return false;
    String text = value.strip();
    return text.length() >= 5 && value.length() <= 2000 && text.chars().anyMatch(Character::isLetter)
        && text.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')
        && !POSTAL_ONLY.matcher(text).find();
  }

  /**
   * Ignores case, accents, punctuation, spacing, street-type abbreviations, a trailing country and postcode. House and
   * unit numbers stay significant, and a missing suburb or city does not match, so different sites are never merged.
   */
  public static String key(String value) {
    if (value == null) return "";
    String text = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    text = text.replaceAll("['’]", "").replaceAll("\\s*/\\s*", "/");
    text = UNIT.matcher(text).replaceAll("$1/");
    List<String> words = new ArrayList<>(Arrays.asList(text.replaceAll("[^a-z0-9/]+", " ").strip().split(" ")));
    int size = words.size();
    if (size > 2 && words.get(size - 2).equals("new") && words.get(size - 1).equals("zealand")) words.subList(size - 2, size).clear();
    else if (size > 1 && words.get(size - 1).equals("nz")) words.remove(size - 1);
    if (words.size() > 1 && words.getLast().matches("[0-9]{4}")) words.removeLast();
    words.replaceAll(word -> WORDS.getOrDefault(word, word));
    return String.join(" ", words).strip();
  }
}
