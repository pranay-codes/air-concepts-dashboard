package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** SR-FR-28, AC-SR-14: the documented contact deep link. */
class XeroContactLinkTest {
  final ExternalLinks links = ExternalLinks.withoutVwork();
  final UUID contact = UUID.fromString("11111111-2222-3333-4444-555555555555");

  @Test void srFr28_buildsTheOrganisationScopedContactLink() {
    assertThat(links.xeroContact("!23abc", contact))
        .isEqualTo("https://go.xero.com/app/!23abc/contacts/contact/11111111-2222-3333-4444-555555555555");
  }

  @Test void srFr28_noLinkWithoutAValidShortCodeAndContact() {
    assertThat(links.xeroContact(null, contact)).isNull();
    assertThat(links.xeroContact("!23abc", null)).isNull();
    for (var unsafe : new String[] {"", "a/b", "../x", "a?b=1", "a b", "x".repeat(40)}) {
      assertThat(links.xeroContact(unsafe, contact)).as(unsafe).isNull();
    }
  }
}
