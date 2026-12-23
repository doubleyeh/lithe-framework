package io.lithe.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigTest {

  enum Mode {
    FAST,
    SLOW
  }

  record ServerSettings(
      @Min(1) @Max(65535) int port,
      @NotBlank String host,
      Duration shutdownTimeout,
      @ConfigProperty(defaultValue = "false") boolean tls) {}

  record DbSettings(String url, @Min(1) int poolSize) {}

  record AppSettings(ServerSettings server, DbSettings db) {}

  record RangeSettings(
      @ConfigProperty(name = "range.min") int min, @ConfigProperty(name = "range.max") int max) {
    RangeSettings {
      if (min > max) {
        throw new IllegalArgumentException("min must be <= max");
      }
    }
  }

  record SecretSettings(@ConfigProperty(name = "db.password") int password) {}

  @TempDir Path tempDir;

  @Test
  void appliesFixedSourcePrecedence() throws Exception {
    Path file = tempDir.resolve("application.properties");
    Files.writeString(file, "app.port=2\nfile.only=yes\n", StandardCharsets.UTF_8);

    ConfigSource defaults = ConfigSources.defaults(Map.of("app.port", "1", "default.only", "d"));
    ConfigSource fileSource = ConfigSources.propertiesFile(file);
    ConfigSource env = ConfigSources.environment(Map.of("APP_PORT", "3"));
    ConfigSource sys = ConfigSources.systemProperties(Map.of("app.port", "4"));
    ConfigSource programmatic = ConfigSources.programmatic(Map.of("app.port", "5"));

    assertEquals(
        "5",
        Config.builder()
            .addSources(defaults, fileSource, env, sys, programmatic)
            .build()
            .get("app.port")
            .orElseThrow());
    assertEquals(
        "4",
        Config.builder()
            .addSources(defaults, fileSource, env, sys)
            .build()
            .get("app.port")
            .orElseThrow());
    assertEquals(
        "3",
        Config.builder()
            .addSources(defaults, fileSource, env)
            .build()
            .get("app.port")
            .orElseThrow());
    assertEquals(
        "2",
        Config.builder().addSources(defaults, fileSource).build().get("app.port").orElseThrow());
    assertEquals("1", Config.builder().addSource(defaults).build().get("app.port").orElseThrow());
    assertEquals(
        "yes",
        Config.builder().addSources(defaults, fileSource).build().get("file.only").orElseThrow());
    assertEquals(
        "d",
        Config.builder()
            .addSources(defaults, fileSource)
            .build()
            .get("default.only")
            .orElseThrow());
    assertFalse(Config.builder().addSource(fileSource).build().contains("missing"));
  }

  @Test
  void failingFileSourceReportsExplicitError() {
    Path missing = tempDir.resolve("missing.properties");
    LitheConfigException ex =
        assertThrows(LitheConfigException.class, () -> ConfigSources.propertiesFile(missing));
    assertEquals(LitheConfigException.Reason.SOURCE_LOAD_FAILED, ex.reason());
    assertTrue(ex.getMessage().contains("missing.properties"));
  }

  @Test
  void convertsTypesListsDurationsAndEnum() {
    Map<String, String> values = new HashMap<>();
    values.put("int", "42");
    values.put("long", "9000000000");
    values.put("double", "1.5");
    values.put("bool", "TRUE");
    values.put("d-ms", "150ms");
    values.put("d-s", "2s");
    values.put("d-m", "3m");
    values.put("d-h", "1h");
    values.put("d-d", "1d");
    values.put("d-iso", "PT45S");
    values.put("list", "a, b,,c ");
    values.put("mode", "fast");
    values.put("nested.key", "env-value");
    Config config =
        Config.builder()
            .addSource(ConfigSources.programmatic(values))
            .addSource(
                ConfigSources.environment(
                    Map.of(
                        "NESTED_KEY",
                        "env-ignored-because-dot-key",
                        "SERVER_MAX_CONNECTIONS",
                        "10")))
            .build();
    assertEquals(42, config.requireInt("int"));
    assertEquals(9000000000L, config.requireLong("long"));
    assertEquals(1.5, config.requireDouble("double"));
    assertTrue(config.requireBoolean("bool"));
    assertEquals(Duration.ofMillis(150), config.requireDuration("d-ms"));
    assertEquals(Duration.ofSeconds(2), config.requireDuration("d-s"));
    assertEquals(Duration.ofMinutes(3), config.requireDuration("d-m"));
    assertEquals(Duration.ofHours(1), config.requireDuration("d-h"));
    assertEquals(Duration.ofDays(1), config.requireDuration("d-d"));
    assertEquals(Duration.ofSeconds(45), config.requireDuration("d-iso"));
    assertEquals(List.of("a", "b", "c"), config.getList("list", List.of()));
    assertEquals(Mode.FAST, config.bind(ModeHolder.class, "").mode());
    assertEquals(10, config.getInt("server.max-connections", 0));
    assertEquals("fallback", config.get("missing", "fallback"));
    assertThrows(LitheConfigException.class, () -> config.getRequired("missing"));
  }

  record ModeHolder(Mode mode) {}

  @Test
  void reportsInvalidValuesWithKeyAndMasksSensitiveValues() {
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "server.port", "abc",
                        "server.enabled", "maybe",
                        "server.timeout", "5x",
                        "server.mode", "unknown",
                        "db.password", "super-secret-raw")))
            .build();
    LitheConfigException intError =
        assertThrows(LitheConfigException.class, () -> config.requireInt("server.port"));
    assertEquals(LitheConfigException.Reason.INVALID_VALUE, intError.reason());
    assertEquals("server.port", intError.key());
    assertTrue(intError.getMessage().contains("server.port"));
    assertTrue(intError.getMessage().contains("abc"));

    LitheConfigException boolError =
        assertThrows(LitheConfigException.class, () -> config.requireBoolean("server.enabled"));
    assertEquals("server.enabled", boolError.key());
    LitheConfigException durationError =
        assertThrows(LitheConfigException.class, () -> config.requireDuration("server.timeout"));
    assertEquals("server.timeout", durationError.key());
    LitheConfigException enumError =
        assertThrows(LitheConfigException.class, () -> config.bind(ModeHolder.class, "server"));
    assertEquals("server.mode", enumError.key());

    LitheConfigException masked =
        assertThrows(LitheConfigException.class, () -> config.bind(SecretSettings.class));
    assertEquals(LitheConfigException.Reason.INVALID_VALUE, masked.reason());
    assertEquals("db.password", masked.key());
    assertFalse(masked.getMessage().contains("super-secret-raw"));
    assertTrue(masked.getMessage().contains("******"));
  }

  @Test
  void bindsValidatedAndNestedRecordsWithPrefix() {
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "lithe.server.port", "8080",
                        "lithe.server.host", "127.0.0.1",
                        "lithe.server.shutdown-timeout", "15s",
                        "lithe.db.url", "jdbc:example",
                        "lithe.db.pool-size", "8")))
            .build();
    AppSettings settings = config.bind(AppSettings.class, "lithe");
    assertEquals(8080, settings.server().port());
    assertEquals("127.0.0.1", settings.server().host());
    assertEquals(Duration.ofSeconds(15), settings.server().shutdownTimeout());
    assertFalse(settings.server().tls());
    assertEquals("jdbc:example", settings.db().url());
    assertEquals(8, settings.db().poolSize());
    assertTrue(config.bind(AppSettings.class, "lithe.").equals(settings));

    Config missing =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of("lithe.server.port", "8080", "lithe.server.host", "h")))
            .build();
    LitheConfigException missingEx =
        assertThrows(
            LitheConfigException.class, () -> missing.bind(ServerSettings.class, "lithe.server"));
    assertEquals(LitheConfigException.Reason.MISSING_REQUIRED, missingEx.reason());
    assertEquals("lithe.server.shutdown-timeout", missingEx.key());

    Config invalidPort =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "server.port", "0",
                        "server.host", "h",
                        "server.shutdown-timeout", "1s")))
            .build();
    LitheConfigException minEx =
        assertThrows(
            LitheConfigException.class, () -> invalidPort.bind(ServerSettings.class, "server"));
    assertEquals(LitheConfigException.Reason.INVALID_VALUE, minEx.reason());
    assertEquals("server.port", minEx.key());

    Config blankHost =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "server.port", "80",
                        "server.host", "  ",
                        "server.shutdown-timeout", "1s")))
            .build();
    LitheConfigException blankEx =
        assertThrows(
            LitheConfigException.class, () -> blankHost.bind(ServerSettings.class, "server"));
    assertEquals("server.host", blankEx.key());
  }

  @Test
  void wrapsRecordConstructorValidationWithConfigurationPath() {
    Config config =
        Config.builder()
            .addSource(ConfigSources.programmatic(Map.of("range.min", "10", "range.max", "5")))
            .build();
    LitheConfigException ex =
        assertThrows(LitheConfigException.class, () -> config.bind(RangeSettings.class));
    assertEquals(LitheConfigException.Reason.INVALID_VALUE, ex.reason());
    assertTrue(ex.getMessage().contains("min must be <= max"));
    assertTrue(ex.getCause() instanceof IllegalArgumentException);

    assertThrows(LitheConfigException.class, () -> config.bind(String.class));
  }
}
