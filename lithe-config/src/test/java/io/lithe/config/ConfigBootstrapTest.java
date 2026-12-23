package io.lithe.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ConfigBootstrapTest {

  @Test
  void classpathPropertiesAndPlaceholders() {
    Config config =
        Config.builder()
            .addSource(ConfigSources.classpathProperties("config-test.properties"))
            .addSource(ConfigSources.defaults(Map.of("app.name", "default")))
            .build();

    assertEquals("lithe-config-test", config.get("app.name", ""));
    assertEquals("8080", config.get("app.port", ""));
    assertEquals("lithe-config-test-host", config.get("app.host", ""));
  }

  @Test
  void environmentOverridesPlaceholderDefault() {
    Config config =
        Config.builder()
            .addSource(ConfigSources.classpathProperties("config-test.properties"))
            .addSource(ConfigSources.programmatic(Map.of("APP_PORT", "9090")))
            .build();

    assertEquals("9090", config.get("app.port", ""));
  }

  @Test
  void missingClasspathResourceIsEmpty() {
    Config config =
        Config.builder()
            .addSource(ConfigSources.classpathProperties("does-not-exist.properties"))
            .build();
    assertTrue(config.get("anything").isEmpty());
  }
}
