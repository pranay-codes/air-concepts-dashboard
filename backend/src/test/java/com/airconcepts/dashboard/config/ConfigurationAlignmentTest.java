package com.airconcepts.dashboard.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** CFG-01, CFG-03, CFG-04: the code, the example file, the documentation and the deployment lists agree. */
class ConfigurationAlignmentTest {

  private static final Path ROOT = Path.of("..");
  private static final Pattern YML_VARIABLE = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]+)");
  private static final Pattern PROPERTY = Pattern.compile(
      "(?:Value\\(\"\\$\\{|ConditionalOnProperty\\(name\\s*=\\s*\")([A-Za-z0-9_.-]+)");

  /** Read only so that an older deployment keeps working. */
  private static final Set<String> LEGACY = Set.of("DASHBOARD_VWORK_MODE");
  /** Set by infra/deploy/compose.yaml from ENVIRONMENT, so a host cannot disagree with itself (ENV-VWORK-01). */
  private static final Set<String> SET_BY_COMPOSE = Set.of("VWORK_ENVIRONMENT");
  /** Mock providers need the local or test profile; the audience keeps its default everywhere. */
  private static final Set<String> NOT_DEPLOYED =
      Set.of("XERO_QUOTE_ACCEPT_MODE", "SUPABASE_JWT_AUDIENCE");

  @Test
  void cfg04_everyVariableIsInTheExampleFileAndTheReference() throws IOException {
    String example = read(".env.EXAMPLE");
    String reference = read("docs/configuration.md");
    for (String variable : variables()) {
      assertThat(reference).as("docs/configuration.md").contains("`" + variable + "`");
      if (!LEGACY.contains(variable)) {
        assertThat(Pattern.compile("(?m)^(# )?" + variable + "=").matcher(example).find())
            .as(".env.EXAMPLE lists %s", variable).isTrue();
      }
    }
  }

  @Test
  void cfg03_everyDeployableVariableCanBeSetAndDeployed() throws IOException {
    String deploy = read("infra/deploy/deploy-backend.sh");
    String parameters = read("infra/scripts/setup-parameters.py");
    for (String variable : variables()) {
      if (LEGACY.contains(variable) || NOT_DEPLOYED.contains(variable) || SET_BY_COMPOSE.contains(variable)) continue;
      assertThat(deploy).as("deploy-backend.sh").contains("]=" + variable + "\n");
      assertThat(parameters).as("setup-parameters.py").containsPattern("API " + variable + "\\b");
    }
  }

  @Test
  void envVwork01_theDeployedEnvironmentComesFromCompose() throws IOException {
    assertThat(read("infra/deploy/compose.yaml")).contains("VWORK_ENVIRONMENT: ${ENVIRONMENT:?");
  }

  @Test
  void cfg01_cfg02_everyApplicationPropertyIsMappedAndNoneUsesTheOldPrefix() throws IOException {
    String yml = read("backend/src/main/resources/application.yml");
    Set<String> used = new TreeSet<>();
    for (String source : javaSources()) {
      var matcher = PROPERTY.matcher(source);
      while (matcher.find()) used.add(matcher.group(1));
    }
    assertThat(used).noneMatch(name -> name.contains("green-line"));
    var loaded = new org.springframework.boot.env.YamlPropertySourceLoader().load("application",
        new org.springframework.core.io.FileSystemResource("src/main/resources/application.yml")).getFirst();
    for (String name : used) {
      if (name.startsWith("dashboard.")) {
        assertThat(loaded.getProperty(name)).as("application.yml maps %s", name).isNotNull();
      }
    }
    assertThat(yml).doesNotContain("green-line");
  }

  private static Set<String> variables() throws IOException {
    Set<String> names = new TreeSet<>();
    var yml = YML_VARIABLE.matcher(read("backend/src/main/resources/application.yml"));
    while (yml.find()) names.add(yml.group(1));
    for (String source : javaSources()) {
      var matcher = PROPERTY.matcher(source);
      while (matcher.find()) {
        if (matcher.group(1).matches("[A-Z][A-Z0-9_]+")) names.add(matcher.group(1));
      }
    }
    return names;
  }

  private static java.util.List<String> javaSources() throws IOException {
    try (var paths = Files.walk(Path.of("src/main/java"))) {
      var files = paths.filter(path -> path.toString().endsWith(".java")).toList();
      var sources = new java.util.ArrayList<String>();
      for (Path file : files) sources.add(Files.readString(file, StandardCharsets.UTF_8));
      return sources;
    }
  }

  private static String read(String path) throws IOException {
    return Files.readString(ROOT.resolve(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
  }
}
