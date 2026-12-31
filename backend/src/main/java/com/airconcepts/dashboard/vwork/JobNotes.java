package com.airconcepts.dashboard.vwork;

import java.util.*;

/** One formatter for all job creation paths. The original contact payload remains available for customer writes. */
final class JobNotes {
  private final Set<String> seen = new HashSet<>();
  private final StringBuilder text = new StringBuilder();

  private static String key(String value) {
    return value.strip().toLowerCase(Locale.ROOT).replaceAll("[\\s,]+"," ").strip();
  }
  private void field(String label, String value) {
    if (value == null || value.isBlank()) return;
    String id = key(value);
    if ("Phone".equals(label) || "DDI".equals(label)) id = "phone:" + id.replaceAll("[()\\s.-]", "").replaceFirst("^(\\+64|0064)", "0");
    if (seen.add(id)) text.append(label).append(": ").append(value.strip()).append('\n');
  }
  private void extra(String line) {
    String[] pair = line.split(":",2);
    if (pair.length != 2) return;
    switch (pair[0].strip().toUpperCase(Locale.ROOT)) {
      case "CONTACT PERSON","OTHER PERSON" -> {
        String[] person = pair[1].split(" — ",2);
        field("Contact",person[0]);
        if (person.length==2) field("Email",person[1]);
      }
      case "PRIMARY EMAIL","EMAIL" -> field("Email",pair[1]);
      case "DDI" -> field("DDI",pair[1]);
      case "MOBILE","DEFAULT","PHONE" -> field("Phone",pair[1]);
      default -> { } // Structured addresses are handled below, never append the raw contact dump.
    }
  }
  String format(VworkClient.NewJob draft) {
    // Quote automation builds the description by joining its scope. Render those lines once with quantities.
    String joined = String.join("; ",draft.scope().stream().map(VworkClient.ScopeLine::description)
        .filter(Objects::nonNull).map(String::strip).toList());
    if (draft.scope().size() < 2 || !joined.equals(draft.description())) field("Description",draft.description());
    field("Contact",draft.contactPerson());
    field("Phone",draft.phone());
    var details = draft.contactDetails();
    if (details != null) {
      field("Phone",details.mobile());
      field("Email",details.email());
      Objects.toString(details.additionalDetails(),"").lines().forEach(this::extra);
    }
    field("Site address",draft.siteAddress());
    if (details != null) {
      field("Delivery address",details.deliveryAddress());
      // Postal details stay on the customer unless explicitly requested in the work instructions.
      if (Objects.toString(draft.notes(),"").toLowerCase(Locale.ROOT).contains("billing address"))
        field("Billing address",details.billingAddress());
    }
    var scope = new java.util.ArrayList<String>();
    var header = Set.copyOf(seen);
    for (var item : draft.scope()) {
      if (item.description()==null || item.description().isBlank()) continue;
      String description = item.description().strip();
      String quantity = Objects.toString(item.quantity(),"").strip();
      boolean same = header.contains(key(description));
      if (same && (quantity.isEmpty() || quantity.matches("1(\\.0+)?"))) continue;
      String line = (same ? "Quantity" : description) +
          (quantity.isEmpty() ? "" : same ? ": " + quantity : " (qty " + quantity + ")");
      seen.add(key(line));
      seen.add(key(description));
      scope.add(line);
    }
    if (!scope.isEmpty()) text.append("\nScope of work:\n- ").append(String.join("\n- ",scope)).append('\n');
    var notes = Objects.toString(draft.notes(),"").lines().map(String::strip).filter(s -> !s.isBlank())
        .filter(s -> seen.add(key(s))).toList();
    if (!notes.isEmpty()) text.append("\nAdditional notes:\n").append(String.join("\n",notes));
    return text.toString().strip();
  }
}
