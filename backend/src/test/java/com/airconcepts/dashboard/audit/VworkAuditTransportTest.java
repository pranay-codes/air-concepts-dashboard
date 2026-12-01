package com.airconcepts.dashboard.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.airconcepts.dashboard.vwork.VworkLiveClient;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class VworkAuditTransportTest {
  @Test void audit02_jsonResponseRetainsNestedValues() throws Exception {
    var recorder = mock(ProviderAuditRecorder.class);
    var delegate = mock(VworkLiveClient.Transport.class);
    String json = "{\"templates\":[{\"name\":\"Service\",\"steps\":[\"Inspect\"]}]}";
    when(delegate.send(any(), anyMap())).thenReturn(new VworkLiveClient.Response(200, Map.of("Content-Type", "application/json"), json.getBytes(StandardCharsets.UTF_8)));
    new VworkAuditTransport(delegate, recorder).send(URI.create("https://example.test/templates.xml"), Map.of());
    verify(recorder).record(eq("VWORK"), eq("GET"), eq("/templates.xml"), eq(200), anyLong(), isNull(), eq(json));
  }
  @Test void audit02_templatesResponseKeepsCompleteXml() throws Exception {
    var recorder = mock(ProviderAuditRecorder.class);
    var delegate = mock(VworkLiveClient.Transport.class);
    String xml = "<templates><template id=\"42\"><name>Service</name><steps><step>Inspect</step></steps></template></templates>";
    var response = new VworkLiveClient.Response(200, Map.of(), xml.getBytes(StandardCharsets.UTF_8));
    when(delegate.send(any(), anyMap())).thenReturn(response);
    new VworkAuditTransport(delegate, recorder).send(URI.create("https://example.test/templates.xml"), Map.of());
    verify(recorder).record(eq("VWORK"), eq("GET"), eq("/templates.xml"), eq(200), anyLong(), isNull(), eq(xml));
  }

  @Test void audit02_cloneRequestKeepsCompleteXml() throws Exception {
    var recorder = mock(ProviderAuditRecorder.class);
    var delegate = mock(VworkLiveClient.Transport.class);
    String xml = "<job><customer_name>Example Customer</customer_name><notes><note>Repair pump</note></notes></job>";
    when(delegate.send(anyString(), any(), any(), anyMap())).thenReturn(new VworkLiveClient.Response(200, Map.of(), "<job/>".getBytes(StandardCharsets.UTF_8)));
    new VworkAuditTransport(delegate, recorder).send("POST", URI.create("https://example.test/jobs/clone.xml"), xml.getBytes(StandardCharsets.UTF_8), Map.of());
    verify(recorder).record(eq("VWORK"), eq("POST"), eq("/jobs/clone.xml"), eq(200), anyLong(), eq(xml), eq("<job/>"));
  }
  @Test void audit01_postWithNoBodyRemainsPost() throws Exception {
    var delegate = mock(VworkLiveClient.Transport.class);
    var recorder = mock(ProviderAuditRecorder.class);
    var response = new VworkLiveClient.Response(204, Map.of(), new byte[0]);
    when(delegate.send(eq("POST"), any(), isNull(), anyMap())).thenReturn(response);
    assertThat(new VworkAuditTransport(delegate, recorder).send("POST", URI.create("https://example.test/jobs"), null, Map.of())).isSameAs(response);
    verify(delegate).send(eq("POST"), any(), isNull(), anyMap());
    verify(delegate, never()).send(any(), anyMap());
  }
  @Test void audit02_sanitisesGzippedXmlResponse() throws Exception {
    var bytes = new ByteArrayOutputStream();
    try (var gzip = new GZIPOutputStream(bytes)) { gzip.write("<job><status>assigned</status><note>private</note></job>".getBytes(StandardCharsets.UTF_8)); }
    var response = new VworkLiveClient.Response(200, Map.of("Content-Encoding", "gzip"), bytes.toByteArray());
    var recorder = mock(ProviderAuditRecorder.class);
    var delegate = mock(VworkLiveClient.Transport.class);
    when(delegate.send(any(), anyMap())).thenReturn(response);
    assertThat(new VworkAuditTransport(delegate, recorder).send(URI.create("https://example.test/jobs.xml?api_key=secret"), Map.of())).isSameAs(response);
    verify(recorder).record(eq("VWORK"), eq("GET"), anyString(), eq(200), anyLong(), isNull(), argThat(body -> body.contains("assigned") && body.contains("private")));
  }

  @Test void audit04_recorderFailureNeverRepeatsOrChangesTheWrite() throws Exception {
    var recorder = mock(ProviderAuditRecorder.class);
    doThrow(new IllegalStateException("private")).when(recorder).record(anyString(), anyString(), anyString(), any(), anyLong(), any(), any());
    var response = new VworkLiveClient.Response(200, Map.of(), "<job/>".getBytes(StandardCharsets.UTF_8));
    var delegate = mock(VworkLiveClient.Transport.class);
    when(delegate.send(anyString(), any(), any(), anyMap())).thenReturn(response);
    var result = new VworkAuditTransport(delegate, recorder).send("POST", URI.create("https://example.test/jobs/clone.xml?api_key=secret"), "<job/>".getBytes(StandardCharsets.UTF_8), Map.of());
    assertThat(result).isSameAs(response);
    verify(delegate, times(1)).send(anyString(), any(), any(), anyMap());
  }

  @Test void audit01_recordsPostAndRemovesSecretsWithoutChangingResponse() throws Exception {
    var recorder = mock(ProviderAuditRecorder.class);
    var response = new VworkLiveClient.Response(400, Map.of(), "<errors><message>private</message></errors>".getBytes(StandardCharsets.UTF_8));
    var delegate = mock(VworkLiveClient.Transport.class);
    when(delegate.send(anyString(), any(), any(), anyMap())).thenReturn(response);
    var transport = new VworkAuditTransport(delegate, recorder);
    var result = transport.send("POST", URI.create("https://example.test/jobs/clone.xml?api_key=secret"), "<job><api_key>secret</api_key></job>".getBytes(StandardCharsets.UTF_8), Map.of());
    assertThat(result).isSameAs(response);
    verify(recorder).record(eq("VWORK"), eq("POST"), argThat(path -> !path.contains("secret")), eq(400), anyLong(), argThat(body -> !body.contains("secret")), argThat(body -> body.contains("private")));
  }
}
