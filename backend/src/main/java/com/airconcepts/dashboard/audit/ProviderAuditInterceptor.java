package com.airconcepts.dashboard.audit;

import java.io.*;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.*;
import org.springframework.http.client.*;

/** Streams the original response to its caller while capturing a bounded diagnostic projection. */
public final class ProviderAuditInterceptor implements ClientHttpRequestInterceptor {
  private static final int LIMIT = 100_000;
  private static final Set<String> SAFE_SEGMENTS = Set.of("api", "v5", "api.xro", "2.0", "invoices", "contacts", "quotes", "accounts", "attachments", "connections", "jobs", "jobs.xml", "clone.xml", "templates.xml", "groups.xml", "token", "connect", "identity");
  private final ProviderAuditRecorder recorder;
  private final String provider;
  private final boolean omitBodies;

  public ProviderAuditInterceptor(ProviderAuditRecorder recorder, String provider, boolean omitBodies) {
    this.recorder = recorder; this.provider = provider; this.omitBodies = omitBodies;
  }

  @Override public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
    long started = System.nanoTime();
    String method = request.getMethod().name(), operation = safePath(request.getURI());
    boolean metadataOnly = omitBodies || ("XERO".equals(provider) && isAttachmentPath(request.getURI()));
    String requestBody = metadataOnly ? null : ProviderBodySanitizer.sanitize(request.getHeaders().getFirst("Content-Type"), body);
    try {
      ClientHttpResponse response = execution.execute(request, body);
      return new Captured(response, recorder, provider, method, operation, requestBody, started, metadataOnly);
    } catch (IOException | RuntimeException failure) {
      record(recorder, provider, method, operation, null, started, requestBody, null);
      throw failure;
    }
  }

  public static boolean isAttachmentPath(URI uri) {
    return java.util.Arrays.stream(uri.getPath().split("/")).anyMatch("attachments"::equalsIgnoreCase);
  }

  static String safePath(URI uri) {
    StringBuilder out = new StringBuilder();
    for (String segment : uri.getPath().split("/")) {
      if (!segment.isEmpty()) out.append('/').append(SAFE_SEGMENTS.contains(segment.toLowerCase(Locale.ROOT)) ? segment.toLowerCase(Locale.ROOT) : "{id}");
    }
    return out.length() <= 200 ? out.toString() : "/{omitted}";
  }

  private static void record(ProviderAuditRecorder recorder, String provider, String method, String path,
      Integer status, long started, String request, String response) {
    try { recorder.record(provider, method, path, status, (System.nanoTime() - started) / 1_000_000, request, response); }
    catch (RuntimeException ignored) { /* recording must never alter the provider result */ }
  }

  private static final class Captured implements ClientHttpResponse {
    private final ClientHttpResponse delegate;
    private final ProviderAuditRecorder recorder;
    private final String provider, method, operation, request;
    private final long started;
    private final boolean omit;
    private final ByteArrayOutputStream captured = new ByteArrayOutputStream();
    private InputStream stream;
    private boolean overflow, recorded, complete;
    Captured(ClientHttpResponse delegate, ProviderAuditRecorder recorder, String provider, String method,
        String operation, String request, long started, boolean omit) {
      this.delegate = delegate; this.recorder = recorder; this.provider = provider; this.method = method;
      this.operation = operation; this.request = request; this.started = started; this.omit = omit;
    }
    @Override public HttpStatusCode getStatusCode() throws IOException { return delegate.getStatusCode(); }
    @Override public String getStatusText() throws IOException { return delegate.getStatusText(); }
    @Override public HttpHeaders getHeaders() { return delegate.getHeaders(); }
    @Override public InputStream getBody() throws IOException {
      if (stream == null) {
        InputStream source = delegate.getBody();
        stream = new InputStream() {
          @Override public int read() throws IOException { int value = source.read(); if (value >= 0) capture(new byte[]{(byte)value}, 0, 1); else complete = true; return value; }
          @Override public int read(byte[] b, int off, int len) throws IOException { int n = source.read(b, off, len); if (n > 0) capture(b, off, n); else if (n < 0) complete = true; return n; }
          @Override public void close() throws IOException { source.close(); }
        };
      }
      return stream;
    }
    private void capture(byte[] bytes, int off, int len) {
      if (omit || overflow) return;
      if (captured.size() + len > LIMIT) { overflow = true; captured.reset(); }
      else captured.write(bytes, off, len);
    }
    @Override public void close() {
      try {
        if (!recorded) {
          recorded = true;
          Integer status;
          try { status = delegate.getStatusCode().value(); } catch (IOException | RuntimeException failure) { status = null; }
          String body = omit || overflow || !complete ? null : ProviderBodySanitizer.sanitize(delegate.getHeaders().getFirst("Content-Type"), captured.toByteArray());
          // GL-XB-02: the limit headers say which limit was hit and how much of the day is left. They carry no secrets.
          String problem = delegate.getHeaders().getFirst("X-Rate-Limit-Problem");
          String remaining = delegate.getHeaders().getFirst("X-DayLimit-Remaining");
          if (problem == null && remaining == null) record(recorder, provider, method, operation, status, started, request, body);
          else recorder.record(provider, method, operation, status, (System.nanoTime() - started) / 1_000_000, request, body,
              problem == null || problem.length() > 40 ? null : problem,
              remaining != null && remaining.matches("\\d{1,9}") ? Integer.valueOf(remaining) : null);
        }
      } catch (RuntimeException ignored) { /* response cleanup must still run */ }
      finally { delegate.close(); }
    }
  }
}
