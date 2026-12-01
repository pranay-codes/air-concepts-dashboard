package com.airconcepts.dashboard.audit;

import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.charset.Charset;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Node;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Preserves supported payloads while removing named credential fields. */
final class ProviderBodySanitizer {
  private static final int MAX_BYTES = 100_000;
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> SECRETS = Set.of("apikey", "accesstoken", "refreshtoken", "idtoken", "token", "authorization", "password", "clientsecret", "secret", "secretkey", "privatekey");
  private ProviderBodySanitizer() {}

  static String sanitize(String contentType, byte[] bytes) {
    if (bytes == null || bytes.length > MAX_BYTES || contentType == null) return null;
    try {
      String type = contentType.toLowerCase(Locale.ROOT);
      if (type.contains("xml")) {
        String result = xml(bytes);
        return result.length() <= MAX_BYTES ? result : null;
      }
      if (!type.contains("json")) return null;
      JsonNode root = JSON.readTree(bytes);
      if (root == null || (!root.isObject() && !root.isArray())) return null;
      boolean changed = redactJson(root);
      String result = changed ? JSON.writeValueAsString(root) : StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
      return result.length() <= MAX_BYTES ? result : null;
    } catch (Exception failure) { return null; }
  }

  private static boolean secret(String name) {
    return SECRETS.contains(name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""));
  }

  private static boolean redactJson(JsonNode node) {
    boolean changed = false;
    if (node.isObject()) {
      ObjectNode object = (ObjectNode) node;
      for (String name : object.propertyNames()) {
        if (secret(name)) { object.put(name, "[REDACTED]"); changed = true; }
        else changed |= redactJson(object.get(name));
      }
    } else if (node.isArray()) {
      for (JsonNode child : node) changed |= redactJson(child);
    }
    return changed;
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
    var document = parser.parse(new ByteArrayInputStream(bytes));
    Node root = document.getDocumentElement();
    boolean changed;
    if (secret(root.getNodeName().replaceFirst("^.*:", ""))) {
      root.setTextContent("[REDACTED]");
      changed = true;
    } else changed = redactXml(root);
    if (!changed) {
      String encoding = document.getXmlEncoding();
      return Charset.forName(encoding == null ? "UTF-8" : encoding).newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }
    var transformerFactory = TransformerFactory.newInstance();
    transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
    var output = new StringWriter();
    transformerFactory.newTransformer().transform(new DOMSource(document), new StreamResult(output));
    return output.toString();
  }

  private static boolean redactXml(Node node) {
    boolean changed = false;
    var attributes = node.getAttributes();
    if (attributes != null) for (int i = 0; i < attributes.getLength(); i++) {
      Node attribute = attributes.item(i);
      if (secret(attribute.getNodeName().replaceFirst("^.*:", ""))) { attribute.setNodeValue("[REDACTED]"); changed = true; }
    }
    for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child.getNodeType() != Node.ELEMENT_NODE) continue;
      if (secret(child.getLocalName() == null ? child.getNodeName().replaceFirst("^.*:", "") : child.getLocalName())) {
        child.setTextContent("[REDACTED]"); changed = true;
      } else changed |= redactXml(child);
    }
    return changed;
  }
}
