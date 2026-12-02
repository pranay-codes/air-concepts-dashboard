package com.airconcepts.dashboard.vworkjobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * The few fields read from a webhook body. The payload is never trusted beyond naming the job to re-read (AD-2): every other
 * value comes from vWork's API. Field names follow the docs, in both the flat form (data_job_id) and the nested one (data.job_id).
 */
public record VworkWebhookEvent(String transactionId, String eventType, String resource, String resourceId, String jobId, Instant eventTime) {
  private static final ObjectMapper JSON = new ObjectMapper();

  /** Empty when the body is not a JSON object, for example XML, which this integration does not read. */
  public static Optional<VworkWebhookEvent> parse(byte[] body) {
    try {
      JsonNode root = JSON.readTree(body);
      if (root == null || !root.isObject()) return Optional.empty();
      String resource = text(root, "resource");
      String resourceId = text(root, "resource_id");
      String dataJob = firstNonNull(text(root, "data_job_id"), text(root.path("data"), "job_id"));
      String jobId = resource != null && resource.equalsIgnoreCase("job") ? resourceId : dataJob;
      return Optional.of(new VworkWebhookEvent(limit(text(root, "transaction_id"), 100), limit(text(root, "event_type"), 80),
          limit(resource, 80), limit(resourceId, 120), jobId != null && jobId.matches("[0-9]{1,32}") ? jobId : null, time(text(root, "event_time"))));
    } catch (java.io.IOException | RuntimeException invalid) { return Optional.empty(); }
  }

  private static String text(JsonNode node, String name) {
    JsonNode value = node.get(name);
    return value == null || value.isNull() || value.isContainerNode() ? null : value.asText();
  }
  private static String firstNonNull(String a, String b) { return a != null ? a : b; }
  private static String limit(String value, int max) { return value == null ? null : value.length() > max ? value.substring(0, max) : value; }
  private static Instant time(String value) {
    try { return value == null ? null : OffsetDateTime.parse(value).toInstant(); }
    catch (RuntimeException invalid) { return null; }
  }
}
