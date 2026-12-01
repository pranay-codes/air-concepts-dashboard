package com.airconcepts.dashboard.audit;

import java.util.Set;
import java.io.ByteArrayInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Fail-closed diagnostic projections. Raw input is never returned. */
final class ProviderBodySanitizer {
  private static final int MAX_BYTES = 100_000;
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> CONTAINERS = Set.of("Invoices", "Contacts", "Quotes", "Elements", "ValidationErrors", "pagination");
  private static final Set<String> NUMBERS = Set.of("ErrorNumber", "page", "pageSize", "pageCount", "itemCount");
  private static final Set<String> STATUSES = Set.of("AUTHORISED", "DRAFT", "SUBMITTED", "DELETED", "VOIDED", "PAID");
  private static final Set<String> VWORK_FIELDS = Set.of("template_id", "template_name", "third_party_id",
      "customer_third_party_id", "customer_id", "customer_name", "group_ids", "notes", "steps", "planned_duration");

  private ProviderBodySanitizer() {}

  static String sanitize(String contentType, byte[] bytes) {
    if (bytes == null || bytes.length > MAX_BYTES || contentType == null) return null;
    try {
      String type = contentType.toLowerCase(java.util.Locale.ROOT);
      if (type.contains("xml")) return xml(bytes);
      if (!type.contains("json")) return null;
      JsonNode root = JSON.readTree(bytes);
      if (root == null || (!root.isObject() && !root.isArray())) return null;
      return JSON.writeValueAsString(project(root, 0));
    } catch (Exception failure) { return null; }
  }

  private static String xml(byte[] bytes) throws Exception {
    var factory = DocumentBuilderFactory.newInstance();
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    var parser = factory.newDocumentBuilder();
    parser.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() {
      @Override public void error(org.xml.sax.SAXParseException error) throws org.xml.sax.SAXException { throw error; }
      @Override public void fatalError(org.xml.sax.SAXParseException error) throws org.xml.sax.SAXException { throw error; }
    });
    var root = parser.parse(new ByteArrayInputStream(bytes)).getDocumentElement();
    if (!Set.of("job", "jobs", "errors", "templates", "groups").contains(root.getTagName())) return null;
    var projection = JSON.createObjectNode();
    projection.put("type", root.getTagName());
    if ("job".equals(root.getTagName())) {
      var fields = projection.putArray("fields");
      for (String field : VWORK_FIELDS.stream().sorted().toList()) {
        var children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
          if (children.item(i) instanceof org.w3c.dom.Element child && field.equals(child.getTagName())) {
            fields.add(field);
            break;
          }
        }
      }
    }
    if ("errors".equals(root.getTagName())) projection.put("errorCount", root.getElementsByTagName("error").getLength());
    var statuses = root.getElementsByTagName("status");
    if (statuses.getLength() == 1) {
      String value = statuses.item(0).getTextContent();
      if (Set.of("assigned", "started", "paused", "completed", "canceled").contains(value)) projection.put("status", value);
    }
    return JSON.writeValueAsString(projection);
  }

  private static JsonNode project(JsonNode node, int depth) {
    if (depth > 12) throw new IllegalArgumentException("body nesting limit");
    if (node.isArray()) {
      ArrayNode output = JSON.createArrayNode();
      if (node.size() > 1000) throw new IllegalArgumentException("body array limit");
      for (JsonNode child : node) if (child.isObject() || child.isArray()) output.add(project(child, depth + 1));
      return output;
    }
    ObjectNode output = JSON.createObjectNode();
    for (String key : CONTAINERS) {
      JsonNode child = node.get(key);
      if (child != null && (child.isObject() || child.isArray())) output.set(key, project(child, depth + 1));
    }
    for (String key : NUMBERS) {
      JsonNode child = node.get(key);
      if (child != null && child.isIntegralNumber() && child.canConvertToInt()) output.put(key, child.intValue());
    }
    JsonNode status = node.get("Status");
    if (status != null && status.isTextual() && STATUSES.contains(status.asText())) output.put("Status", status.asText());
    return output;
  }
}
