package com.airconcepts.dashboard.web;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.airconcepts.dashboard.vwork.MockVworkClient;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkCredential;
import com.airconcepts.dashboard.vworkjobs.VworkWebhookEvent;
import com.airconcepts.dashboard.vworkjobs.VworkWebhookInbox;
import com.airconcepts.dashboard.vworkjobs.VworkWebhookVerifier;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** GL-VJ-09: the one public endpoint is authenticated only by vWork's HMAC signature. */
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class VworkWebhookControllerTest {
  private static final String PATH = "/api/v1/webhooks/vwork";
  private static final String KEY = "synthetic-api-key";
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder jwtDecoder;
  @MockitoBean VworkConnectionService connections;
  @MockitoBean VworkWebhookInbox inbox;

  @BeforeEach void connected() {
    when(connections.systemAccess()).thenReturn(new VworkConnectionService.Access("1", new VworkCredential(KEY), new MockVworkClient(), true));
  }

  private static String sign(String body, String key) throws Exception {
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
  }
  private static final String BODY = "{\"transaction_id\":\"t-9\",\"event_type\":\"job_completed\",\"resource\":\"Job\",\"resource_id\":8621412}";

  @Test void glvj09_aValidSignatureIsStoredOnceAndAcknowledgedWith200() throws Exception {
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header(VworkWebhookVerifier.HEADER, sign(BODY, KEY))).andExpect(status().isOk());
    verify(inbox).store(eq("t:t-9"), argThat((VworkWebhookEvent event) -> "8621412".equals(event.jobId())), any(byte[].class), eq(true));
  }

  @Test void glvj09_aRepeatedDeliveryIsStillAcknowledgedSoVworkStopsSendingIt() throws Exception {
    when(inbox.store(anyString(), any(), any(byte[].class), anyBoolean())).thenReturn(false);
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header(VworkWebhookVerifier.HEADER, sign(BODY, KEY))).andExpect(status().isOk());
  }

  @Test void glvj09_anEventWithoutATransactionIdIsKeyedByItsBody() throws Exception {
    String body = "{\"event_type\":\"job_started\",\"resource\":\"Job\",\"resource_id\":7}";
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
        .header(VworkWebhookVerifier.HEADER, sign(body, KEY))).andExpect(status().isOk());
    verify(inbox).store(startsWith("h:"), any(), any(byte[].class), eq(true));
  }

  @Test void glvj09_noSignatureWrongKeyOrTamperedBodyIsRejectedAndNothingIsStored() throws Exception {
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isUnauthorized());
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header(VworkWebhookVerifier.HEADER, sign(BODY, "another-key"))).andExpect(status().isUnauthorized());
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY.replace("8621412", "1"))
        .header(VworkWebhookVerifier.HEADER, sign(BODY, KEY))).andExpect(status().isUnauthorized());
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header(VworkWebhookVerifier.HEADER, "not-a-digest")).andExpect(status().isUnauthorized());
    verifyNoInteractions(inbox);
  }

  @Test void glvj09_withoutAVworkConnectionNothingCanBeVerifiedSoTheEndpointIsUnavailable() throws Exception {
    when(connections.systemAccess()).thenThrow(new ApiFailure(org.springframework.http.HttpStatus.CONFLICT, "VWORK_NOT_CONNECTED", "x"));
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header(VworkWebhookVerifier.HEADER, sign(BODY, KEY))).andExpect(status().isServiceUnavailable());
    verifyNoInteractions(inbox);
  }

  @Test void glvj09_aBodyOverTheLimitIsRefusedBeforeItIsRead() throws Exception {
    String big = "{\"pad\":\"" + "x".repeat(VworkWebhookController.MAX_BODY) + "\"}";
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(big)
        .header(VworkWebhookVerifier.HEADER, sign(big, KEY))).andExpect(status().isContentTooLarge());
    verifyNoInteractions(inbox);
  }

  @Test void glvj09_aSignedXmlBodyIsAcknowledgedAndRecordedAsUnsupportedNotRetried() throws Exception {
    String xml = "<event><resource_id>5</resource_id></event>";
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_XML).content(xml)
        .header(VworkWebhookVerifier.HEADER, sign(xml, KEY))).andExpect(status().isOk());
    verify(inbox).store(startsWith("h:"), isNull(), any(byte[].class), eq(false));
  }

  @Test void glvj09_otherMethodsAndPathsStayBehindAuthentication() throws Exception {
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(PATH)).andExpect(status().isUnauthorized());
    mvc.perform(post(PATH + "/extra").contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header(VworkWebhookVerifier.HEADER, sign(BODY, KEY))).andExpect(status().isUnauthorized());
  }
}
