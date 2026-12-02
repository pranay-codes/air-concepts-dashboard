package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.vworkjobs.VworkWebhookAuthenticator;
import com.airconcepts.dashboard.vworkjobs.VworkWebhookEvent;
import com.airconcepts.dashboard.vworkjobs.VworkWebhookInbox;
import com.airconcepts.dashboard.vworkjobs.VworkWebhookVerifier;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public endpoint for vWork webhooks (GL-VJ-09). It carries no bearer token, so the HMAC signature is the only credential:
 * nothing is stored for an unsigned or wrongly signed request. A valid delivery is stored once and acknowledged with 200,
 * as vWork requires, and is processed afterwards by a fresh read of the job.
 */
@Hidden
@RestController
@RequestMapping("/api/v1/webhooks/vwork")
public class VworkWebhookController {
  static final int MAX_BODY = 64 * 1024;
  static final int MAX_PER_MINUTE = 600;
  private static final Logger log = LoggerFactory.getLogger(VworkWebhookController.class);
  private final VworkWebhookAuthenticator authenticator;
  private final VworkWebhookInbox inbox;
  private final java.time.Clock clock;
  private final AtomicInteger count = new AtomicInteger();
  private volatile long window;
  public VworkWebhookController(VworkWebhookAuthenticator authenticator, VworkWebhookInbox inbox, java.time.Clock clock) {
    this.authenticator = authenticator; this.inbox = inbox; this.clock = clock;
  }

  @PostMapping(consumes = MediaType.ALL_VALUE)
  public ResponseEntity<Void> receive(HttpServletRequest request) throws IOException {
    if (limited()) return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "60").build();
    byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
    if (body.length > MAX_BODY) return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
    String signature = request.getHeader(VworkWebhookVerifier.HEADER);
    if (signature == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    switch (authenticator.check(body, signature)) {
      case UNAVAILABLE -> { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
      case REJECTED -> {
        log.warn("Rejected a vWork webhook with an invalid signature");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
      }
      case ACCEPTED -> { }
    }
    for (byte b : body) if (b == 0) return ResponseEntity.badRequest().build();
    var event = VworkWebhookEvent.parse(body).orElse(null);
    String dedupe = event != null && event.transactionId() != null && !event.transactionId().isBlank()
        ? "t:" + event.transactionId() : "h:" + sha256(body);
    inbox.store(dedupe, event, body, event != null);
    return ResponseEntity.ok().build();
  }

  private boolean limited() {
    long minute = clock.millis() / 60000;
    synchronized (this) {
      if (minute != window) { window = minute; count.set(0); }
      return count.incrementAndGet() > MAX_PER_MINUTE;
    }
  }
  private static String sha256(byte[] body) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body)); }
    catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
  }
}
