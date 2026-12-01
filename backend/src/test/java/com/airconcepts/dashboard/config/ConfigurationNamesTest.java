package com.airconcepts.dashboard.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

/**
 * CFG-01, CFG-02: each variable must reach its application property when it comes from a property file,
 * which is how the local profile reads the repo-root .env (no environment-variable name mapping applies).
 */
class ConfigurationNamesTest {

  /** variable, application property, default, sample value. */
  private static final String[][] SETTINGS = {
    {"XERO_QUOTE_WORKFLOW_ENABLED", "dashboard.xero.quote-workflow-enabled", "false", "true"},
    {"XERO_INVOICE_WRITE_ENABLED", "dashboard.xero.invoice-write-enabled", "false", "true"},
    {"XERO_ATTACHMENT_WRITE_ENABLED", "dashboard.xero.attachment-write-enabled", "false", "true"},
    {"XERO_INVOICE_MODE", "dashboard.xero.invoice-mode", "disabled", "mock"},
    {"XERO_QUOTE_ACCEPT_MODE", "dashboard.xero.quote-accept-mode", "disabled", "mock"},
    {"WORKFLOW_SYNC_ENABLED", "dashboard.workflow.sync.enabled", "true", "false"},
    {"FORECAST_SYNC_ENABLED", "dashboard.forecast.sync.enabled", "true", "false"},
    {"FORECAST_FINANCIAL_YEAR_START_MONTH", "dashboard.forecast.financial-year-start-month", "4", "7"},
    {"DASHBOARD_PROVIDER_AUDIT_RETENTION_DAYS", "dashboard.provider-audit.retention-days", "30", "60"},
    {"VWORK_MODE", "dashboard.vwork.mode", "", "mock"},
    {"VWORK_JOB_CREATION_ENABLED", "dashboard.vwork.job-creation-enabled", "false", "true"},
    {"XERO_DIAGNOSTICS_ENABLED", "dashboard.diagnostics.xero.enabled", "false", "true"},
    {"XERO_DIAGNOSTICS_INCLUDE_BODIES", "dashboard.diagnostics.xero.include-bodies", "false", "true"},
    {"XERO_DIAGNOSTICS_MAX_BODY_CHARS", "dashboard.diagnostics.xero.max-body-chars", "4000", "120"},
  };

  @Test
  void cfg02_defaultsAreUnchangedWhenNothingIsSet() throws IOException {
    var environment = applicationYml(Map.of());
    for (String[] setting : SETTINGS) {
      assertThat(environment.getProperty(setting[1])).as(setting[1]).isEqualTo(setting[2]);
    }
  }

  @Test
  void cfg01_cfg02_eachVariableFromAPropertyFileReachesItsProperty() throws IOException {
    Map<String, Object> file = new LinkedHashMap<>();
    for (String[] setting : SETTINGS) file.put(setting[0], setting[3]);
    var environment = applicationYml(file);
    for (String[] setting : SETTINGS) {
      assertThat(environment.getProperty(setting[1])).as(setting[0]).isEqualTo(setting[3]);
    }
  }

  @Test
  void cfg03_theOlderVworkModeNameStillWorksAndTheNewNameWins() throws IOException {
    assertThat(applicationYml(Map.of("DASHBOARD_VWORK_MODE", "live")).getProperty("dashboard.vwork.mode"))
        .isEqualTo("live");
    assertThat(applicationYml(Map.of("DASHBOARD_VWORK_MODE", "live", "VWORK_MODE", "mock"))
        .getProperty("dashboard.vwork.mode")).isEqualTo("mock");
  }

  /** The default document of the real application.yml, over a plain property file standing in for .env. */
  private static StandardEnvironment applicationYml(Map<String, Object> file) throws IOException {
    var environment = new StandardEnvironment();
    // Drop the machine's own environment so a developer's variables cannot change the result.
    environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
    environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
    environment.getPropertySources().addLast(new MapPropertySource("env-file", file));
    var resource = new FileSystemResource("src/main/resources/application.yml");
    assertThat(resource.exists()).isTrue();
    environment.getPropertySources().addLast(
        new YamlPropertySourceLoader().load("application", resource).getFirst());
    return environment;
  }
}
