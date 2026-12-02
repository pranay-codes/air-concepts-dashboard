package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.vwork.VworkConnectionService;
import org.springframework.stereotype.Component;

/**
 * Checks a webhook's signature against the connected vWork account's key (GL-VJ-09). The key lookup is a system call with no
 * signed-in user, so it lives here and not in a controller.
 */
@Component
public class VworkWebhookAuthenticator {
  public enum Result { ACCEPTED, REJECTED, UNAVAILABLE }
  private final VworkConnectionService connections;
  public VworkWebhookAuthenticator(VworkConnectionService connections) { this.connections = connections; }

  public Result check(byte[] body, String signature) {
    byte[] key;
    try { key = connections.systemAccess().credential().webhookKey(); }
    catch (RuntimeException notConnected) { return Result.UNAVAILABLE; }
    return VworkWebhookVerifier.verify(key, body, signature) ? Result.ACCEPTED : Result.REJECTED;
  }
}
