package com.airconcepts.dashboard.audit;

import com.airconcepts.dashboard.vwork.VworkLiveClient;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Audits live vWork HTTP without retaining credential-bearing URLs. */
public final class VworkAuditTransport implements VworkLiveClient.Transport {
  private final VworkLiveClient.Transport delegate;
  private final ProviderAuditRecorder recorder;
  public VworkAuditTransport(VworkLiveClient.Transport delegate, ProviderAuditRecorder recorder) {
    this.delegate = delegate; this.recorder = recorder;
  }
  @Override public VworkLiveClient.Response send(URI uri, Map<String, String> headers) throws Exception {
    return invoke("GET", uri, null, headers);
  }
  @Override public VworkLiveClient.Response send(String method, URI uri, byte[] body, Map<String, String> headers) throws Exception {
    return invoke(method, uri, body, headers);
  }
  private VworkLiveClient.Response invoke(String method, URI uri, byte[] body, Map<String, String> headers) throws Exception {
    long started = System.nanoTime();
    VworkLiveClient.Response response = null;
    try {
      response = body == null && "GET".equals(method) ? delegate.send(uri, headers) : delegate.send(method, uri, body, headers);
      return response;
    } finally {
      try {
        String request = ProviderBodySanitizer.sanitize("application/xml", body);
        String result = response == null ? null : responseBody(response);
        recorder.record("VWORK", method, ProviderAuditInterceptor.safePath(uri), response == null ? null : response.status(),
            (System.nanoTime() - started) / 1_000_000, request, result);
      } catch (RuntimeException ignored) { /* auditing must not change provider behaviour */ }
    }
  }
  private static String responseBody(VworkLiveClient.Response response) {
    try {
      byte[] bytes = response.body();
      String encoding = response.headers().entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("Content-Encoding"))
          .map(Map.Entry::getValue).findFirst().orElse("");
      if (encoding.equalsIgnoreCase("gzip")) {
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) { bytes = gzip.readNBytes(100_001); }
      } else if (!encoding.isBlank()) return null;
      String contentType = response.headers().entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("Content-Type"))
          .map(Map.Entry::getValue).findFirst().orElse("application/xml");
      return ProviderBodySanitizer.sanitize(contentType, bytes);
    } catch (Exception failure) { return null; }
  }
}
