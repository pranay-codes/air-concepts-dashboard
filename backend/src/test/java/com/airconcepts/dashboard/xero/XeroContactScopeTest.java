package com.airconcepts.dashboard.xero;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** SR-INT-06, AC-SR-13: contact write access is asked for only when the feature is switched on. */
class XeroContactScopeTest {
  static XeroSettings settings(boolean quoteWorkflow, boolean contactWrite) {
    return new XeroSettings("client", "secret", "https://api.example.invalid/api/v1/xero/callback",
        "https://app.example.invalid/settings", quoteWorkflow, false, contactWrite);
  }

  @Test void srInt06_withTheFlagOffTheScopeIsNeverRequested() {
    assertThat(XeroScopes.requested(true, true, false)).doesNotContain("accounting.contacts");
    assertThat(XeroScopes.requested(true, true)).doesNotContain("accounting.contacts");
    assertThat(settings(false, false).authorizationUrl("state")).doesNotContain("accounting.contacts");
    assertThat(settings(false, false).contactWriteEnabled()).isFalse();
  }

  @Test void srInt06_withTheFlagOnWriteAndReadAccessAreRequested() {
    assertThat(XeroScopes.requested(false, false, true)).contains("accounting.contacts", "accounting.contacts.read");
    assertThat(settings(false, true).contactWriteEnabled()).isTrue();
  }

  @Test void srInt06_contactCreationDoesNotSwitchOnTheQuoteWorkflow() {
    assertThat(settings(false, true).quoteWorkflowEnabled()).isFalse();
    assertThat(settings(true, false).quoteWorkflowEnabled()).isTrue();
  }
}
