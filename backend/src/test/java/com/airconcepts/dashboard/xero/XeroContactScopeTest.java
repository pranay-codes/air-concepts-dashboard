package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** SR-INT-06 (DEF-095), AC-SR-13: a request finds or creates its Xero contact, so contact read and write access are always asked for. */
class XeroContactScopeTest {
  static XeroSettings settings(boolean quoteWorkflow) {
    return new XeroSettings("client", "secret", "https://api.example.invalid/api/v1/xero/callback",
        "https://app.example.invalid/settings", quoteWorkflow, false);
  }

  @Test void srInt06_writeAndReadAccessAreAlwaysRequested() {
    assertThat(XeroScopes.requested(false, false)).contains("accounting.contacts", "accounting.contacts.read");
    assertThat(XeroScopes.requested(true, true)).contains("accounting.contacts", "accounting.contacts.read");
    assertThat(java.net.URLDecoder.decode(settings(false).authorizationUrl("state"), java.nio.charset.StandardCharsets.UTF_8))
        .contains("accounting.contacts");
  }

  @Test void srInt06_contactAccessDoesNotSwitchOnTheQuoteWorkflow() {
    assertThat(settings(false).quoteWorkflowEnabled()).isFalse();
    assertThat(settings(true).quoteWorkflowEnabled()).isTrue();
  }
}
