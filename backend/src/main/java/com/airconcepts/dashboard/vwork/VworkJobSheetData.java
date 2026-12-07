package com.airconcepts.dashboard.vwork;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import org.w3c.dom.Element;

final class VworkJobSheetData {
  private static final Set<String> INTERNAL = Set.of("id", "group_ids", "attachment_id", "signature_id",
      "has_pod", "api_key", "token", "data", "url", "attachment_url", "signature_url");
  private final List<VworkJobSheet.Line> lines = new ArrayList<>();
  private final List<VworkJobSheet.Image> images = new ArrayList<>();
  private final List<VworkJobSheet.Field> details = new ArrayList<>();
  private final Function<String, byte[]> download;
  private long imageBytes;

  VworkJobSheetData(Function<String, byte[]> download) { this.download = download; }

  VworkJobSheet read(VworkClient.Job job, Element root) {
    fields("Job information", "", root, 0);
    if (job.completedAt() != null) add("Job information", "Completed at", job.completedAt().toString());
    else add("Job information", "Actual finish", finish(value(root, "actual_start_at"), value(root, "actual_duration")));
    if (value(root, "planned_end_at").isBlank())
      add("Job information", "Planned end", finish(value(root, "planned_start_at"), value(root, "planned_duration")));
    if ("true".equalsIgnoreCase(value(root, "has_pod"))) {
      image("Proof of delivery", "Proof of delivery", "/jobs/" + job.id() + "/proof_of_delivery.png");
    }
    return new VworkJobSheet(job.id(), List.copyOf(lines), List.copyOf(images), List.copyOf(details));
  }

  void customer(Element root) {
    add("Customer and asset information", "Customer name", value(root, "name"));
    for (var element : children(root)) {
      if ("delivery_contact".equals(element.getTagName()))
        fields("Customer and asset information", "Delivery contact", element, 1);
    }
  }

  void asset(Element root) {
    fields("Customer and asset information", "Asset", root, 1);
    String attachmentId = value(root, "attachment_id");
    if (attachmentId.isBlank()) return;
    if (!attachmentId.matches("[A-Za-z0-9_-]{1,128}")) throw invalid("VWORK_JOB_SHEET_MEDIA_UNSUPPORTED");
    image("Photos", "Asset photo", "/attachments/" + attachmentId + ".jpeg");
  }

  private void fields(String section, String prefix, Element parent, int depth) {
    if (depth > 12) throw invalid("VWORK_JOB_SHEET_TOO_COMPLEX");
    var elements = children(parent);
    for (int index = 0; index < elements.size(); index++) {
      var element = elements.get(index);
      String key = element.getTagName();
      if (INTERNAL.contains(key)) continue;
      if ("custom_field".equals(key)) {
        customField(section, prefix, element);
      } else if (!children(element).isEmpty()) {
        String heading = depth == 0 ? sectionFor(key) : section;
        String name = depth == 0 ? "" : label(key);
        if ("step".equals(key)) name = "Step " + (index + 1);
        fields(heading, name.isEmpty() ? prefix : join(prefix, name), element, depth + 1);
      } else {
        String text = element.getTextContent().strip();
        if (text.isEmpty()) continue;
        if ("planned_duration".equals(key) || "actual_duration".equals(key)) text = duration(text);
        add(depth == 0 ? sectionFor(key) : section, join(prefix, label(key)), text);
      }
    }
  }

  private void customField(String section, String prefix, Element field) {
    String name = value(field, "name");
    boolean jobField = !"Customer and asset information".equals(section);
    if (jobField && details.size() >= 4000) throw invalid("VWORK_JOB_SHEET_TOO_COMPLEX");
    String label = name.isBlank() ? "Custom field" : name;
    String type = value(field, "type").toLowerCase(Locale.ROOT);
    String content = value(field, "value");
    String attachment = value(field, "attachment_id");
    String signature = value(field, "signature_id");
    if (!attachment.isBlank() || !signature.isBlank() || "image".equals(type) || "signature".equals(type)) {
      boolean signed = "signature".equals(type) || !signature.isBlank();
      String id = !signature.isBlank() ? signature : !attachment.isBlank() ? attachment : content;
      if (id.isBlank()) {
        if (jobField) details.add(new VworkJobSheet.Field(safe(label), "", null));
        return;
      }
      if (!id.matches("[A-Za-z0-9_-]{1,128}") || content.toLowerCase(Locale.ROOT).contains(".pdf"))
        throw invalid("VWORK_JOB_SHEET_MEDIA_UNSUPPORTED");
      var media = image(signed ? "Proof of delivery" : "Photos", jobField ? label : join(prefix, label),
          signed ? "/signatures/" + id + ".png" : "/attachments/" + id + ".jpeg");
      if (jobField) details.add(new VworkJobSheet.Field(safe(label), "", media));
      return;
    }
    var values = new ArrayList<String>();
    if (!content.isBlank()) values.add(content);
    for (var group : children(field)) {
      if ("values".equals(group.getTagName())) {
        for (var item : children(group)) if (!item.getTextContent().isBlank()) values.add(item.getTextContent().strip());
      }
    }
    String text = String.join("\n", values);
    add(jobField ? "Job details" : section, join(prefix, label), text);
    if (jobField) details.add(new VworkJobSheet.Field(safe(label), safe(text), null));
  }

  private VworkJobSheet.Image image(String section, String label, String path) {
    if (images.size() >= 60) throw invalid("VWORK_JOB_SHEET_TOO_COMPLEX");
    byte[] content = download.apply(path);
    imageBytes += content.length;
    if (imageBytes > 24_000_000) throw invalid("VWORK_JOB_SHEET_TOO_COMPLEX");
    var image = new VworkJobSheet.Image(section, safe(label), content);
    images.add(image);
    return image;
  }

  private void add(String section, String label, String text) {
    if (text.isBlank()) return;
    if (lines.size() >= 4000 || text.length() > 20_000) throw invalid("VWORK_JOB_SHEET_TOO_COMPLEX");
    lines.add(new VworkJobSheet.Line(section, safe(label), safe(text)));
  }

  private static String safe(String value) {
    return value.replaceAll("(?i)https?://\\S+\\?\\S*", "[temporary URL]");
  }

  private static String finish(String start, String duration) {
    if (start.isBlank() || duration.isBlank()) return "";
    try {
      String offset = start.matches(".*[+-]\\d{2}$") ? start + ":00" : start;
      Instant time = OffsetDateTime.parse(offset).toInstant();
      return time.plusSeconds(Long.parseLong(duration)).toString();
    } catch (DateTimeParseException | NumberFormatException | ArithmeticException ignored) {
      return "";
    }
  }

  private static String duration(String seconds) {
    try {
      long value = Long.parseLong(seconds);
      return "%dh %02dm %02ds".formatted(value / 3600, value / 60 % 60, value % 60);
    } catch (NumberFormatException unexpected) {
      return seconds;
    }
  }

  private static String sectionFor(String key) {
    if (key.startsWith("customer") || key.contains("contact") || key.contains("asset")) return "Customer and asset information";
    return switch (key) {
      case "steps" -> "Job steps";
      case "location", "address", "latitude", "longitude" -> "Location";
      case "notes" -> "Job notes";
      case "hazards", "tags", "enable_hazards", "is_incident" -> "Health and safety";
      case "signed_at", "signed_by" -> "Proof of delivery";
      case "invoice", "line_items", "equipment" -> "Materials and equipment";
      default -> "Job information";
    };
  }

  private static String label(String key) {
    String text = key.replace('_', ' ');
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  private static String join(String prefix, String label) { return prefix.isBlank() ? label : prefix + " / " + label; }

  private static String value(Element parent, String key) {
    return children(parent).stream().filter(e -> e.getTagName().equals(key)).findFirst()
        .map(e -> e.getTextContent().strip()).orElse("");
  }

  private static List<Element> children(Element parent) {
    var result = new ArrayList<Element>();
    for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node instanceof Element element) result.add(element);
    }
    return result;
  }

  private static VworkFailure invalid(String code) {
    return new VworkFailure(code, "The job sheet data could not be processed.", 422, null);
  }
}
