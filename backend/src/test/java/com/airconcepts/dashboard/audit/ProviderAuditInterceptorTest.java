package com.airconcepts.dashboard.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ProviderAuditInterceptorTest {
  @Test void audit04_auditFailureDoesNotChangeAWriteResponse() {
    var recorder = mock(ProviderAuditRecorder.class);
    doThrow(new IllegalStateException("private")).when(recorder).record(anyString(), anyString(), anyString(), any(), anyLong(), any(), any());
    var builder = RestClient.builder().baseUrl("https://api.xero.com")
        .requestInterceptor(new ProviderAuditInterceptor(recorder, "XERO", false));
    var server = MockRestServiceServer.bindTo(builder).build();
    String body = "{\"Invoices\":[{\"Status\":\"AUTHORISED\"}]}";
    server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    assertThat(builder.build().post().uri("/api.xro/2.0/Invoices").contentType(MediaType.APPLICATION_JSON)
        .body(body).retrieve().body(String.class)).isEqualTo(body);
    verify(recorder).record(eq("XERO"), eq("POST"), anyString(), eq(200), anyLong(), any(), any());
    server.verify();
  }

  @Test void audit03_oauthBodiesAreNeverRecorded() {
    var recorder = mock(ProviderAuditRecorder.class);
    var builder = RestClient.builder().baseUrl("https://identity.xero.com")
        .requestInterceptor(new ProviderAuditInterceptor(recorder, "XERO", true));
    var server = MockRestServiceServer.bindTo(builder).build();
    String body = "{\"access_token\":\"secret\"}";
    server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    assertThat(builder.build().post().uri("/connect/token").contentType(MediaType.APPLICATION_JSON)
        .body("{\"refresh_token\":\"secret\"}").retrieve().body(String.class)).isEqualTo(body);
    verify(recorder).record(eq("XERO"), eq("POST"), anyString(), eq(200), anyLong(), isNull(), isNull());
  }

  @Test void glXb02_theLimitHitAndTheRemainingDailyCallsAreRecorded() {
    var recorder = mock(ProviderAuditRecorder.class);
    var builder = RestClient.builder().baseUrl("https://api.xero.com")
        .requestInterceptor(new ProviderAuditInterceptor(recorder, "XERO", false));
    var server = MockRestServiceServer.bindTo(builder).build();
    var headers = new org.springframework.http.HttpHeaders();
    headers.add("X-Rate-Limit-Problem", "day");
    headers.add("X-DayLimit-Remaining", "0");
    server.expect(anything()).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON).headers(headers));
    builder.build().get().uri("/api.xro/2.0/Invoices").retrieve().body(String.class);
    verify(recorder).record(eq("XERO"), eq("GET"), anyString(), eq(200), anyLong(), any(), any(), eq("day"), eq(0));
    server.verify();
  }

  @Test void audit01_transportFailureRecordsUnknownWithoutSecrets() {
    var recorder = mock(ProviderAuditRecorder.class);
    var builder = RestClient.builder().baseUrl("https://api.xero.com")
        .requestInterceptor(new ProviderAuditInterceptor(recorder, "XERO", false));
    var server = MockRestServiceServer.bindTo(builder).build();
    server.expect(anything()).andRespond(request -> { throw new java.io.IOException("private secret"); });
    assertThatThrownBy(() -> builder.build().get().uri("/api.xro/2.0/Invoices?api_key=secret").retrieve().body(String.class))
        .isInstanceOf(org.springframework.web.client.ResourceAccessException.class);
    verify(recorder).record(eq("XERO"), eq("GET"), argThat(path -> !path.contains("secret")), isNull(), anyLong(), any(), isNull());
  }

  @Test void audit04_preservesResponseAndDoesNotRecordSecrets() {
    var recorder = mock(ProviderAuditRecorder.class);
    var builder = RestClient.builder().baseUrl("https://api.xero.com")
        .requestInterceptor(new ProviderAuditInterceptor(recorder, "XERO", false));
    var server = MockRestServiceServer.bindTo(builder).build();
    String body = "{\"Invoices\":[{\"Name\":\"private\",\"Status\":\"AUTHORISED\"}]}";
    server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    assertThat(builder.build().get().uri("/api.xro/2.0/Invoices?api_key=secret").retrieve().body(String.class)).isEqualTo(body);
    verify(recorder).record(eq("XERO"), eq("GET"), argThat(path -> !path.contains("secret")), eq(200), anyLong(), any(), argThat(value -> value != null && value.contains("private")));
    server.verify();
  }
}
