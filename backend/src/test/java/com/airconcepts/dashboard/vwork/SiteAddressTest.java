package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SiteAddressTest {
  @Test void def085_onlyAPhysicalAddressIsValid() {
    assertThat(SiteAddress.valid("12 Smith Street, Auckland")).isTrue();
    for (String bad : new String[] {null, "", "   ", "1234", "99999 0000", "PO Box 12, Auckland", "P.O. Box 4",
        "Private Bag 92019", "Bad\u0001 Street", "x".repeat(2001)})
      assertThat(SiteAddress.valid(bad)).as("%s", bad).isFalse();
  }

  @Test void def085_formattingDifferencesAreTheSameSite() {
    var key = SiteAddress.key("12 Smith Street, Māngere, Auckland");
    for (String same : new String[] {"12 smith st mangere auckland", "12 Smith St., Mangere, Auckland 2022",
        "  12  SMITH STREET\nMangere\nAuckland\nNew Zealand", "12 Smith St, Mangere, Auckland 2022, NZ"})
      assertThat(SiteAddress.key(same)).as(same).isEqualTo(key);
    assertThat(SiteAddress.key("Unit 2, 14 Kauri Rd")).isEqualTo(SiteAddress.key("2/14 Kauri Road"));
  }

  @Test void def085_differentSitesStayDifferent() {
    var key = SiteAddress.key("12 Smith Street, Auckland");
    for (String other : new String[] {"12A Smith Street, Auckland", "21 Smith Street, Auckland", "1/12 Smith Street, Auckland",
        "12 Smith Street", "12 Smith Road, Auckland"})
      assertThat(SiteAddress.key(other)).as(other).isNotEqualTo(key);
  }
}
