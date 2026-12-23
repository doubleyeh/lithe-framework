package io.lithe.config.yaml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.config.Config;
import io.lithe.config.ConfigSource;
import io.lithe.config.ConfigSources;
import io.lithe.config.LitheConfigException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YamlConfigSourcesTest {

  @TempDir Path tempDir;

  @Test
  void loadsNestedYamlAndAppliesPriority() throws Exception {
    Path file = tempDir.resolve("application.yaml");
    Files.writeString(
        file,
        """
        server:
          port: 8080
          max-connections: 120
          enabled: true
          shutdown-timeout: 15s
          tags: [a, b, c]
        db:
          password: super-secret
          pool:
            size: 8
        """,
        StandardCharsets.UTF_8);
    Config config =
        Config.builder()
            .addSources(
                ConfigSources.defaults(Map.of("server.port", "9090", "default.only", "d")),
                YamlConfigSources.file(file),
                ConfigSources.programmatic(Map.of("server.port", "7070")))
            .build();
    assertEquals(7070, config.requireInt("server.port"));
    assertEquals(120, config.requireInt("server.max-connections"));
    assertTrue(config.requireBoolean("server.enabled"));
    assertEquals(
        java.time.Duration.ofSeconds(15), config.requireDuration("server.shutdown-timeout"));
    assertEquals(List.of("a", "b", "c"), config.getList("server.tags", List.of()));
    assertEquals(8, config.requireInt("db.pool.size"));
    assertEquals("super-secret", config.getRequired("db.password"));
    assertEquals("d", config.getRequired("default.only"));
  }

  @Test
  void supportsInlineYamlAndMultipleDocuments() {
    ConfigSource source = YamlConfigSources.yaml("a: 1\n---\nb: two\nlist:\n  - x\n  - y\n");
    Config config = Config.builder().addSource(source).build();
    assertEquals(1, config.requireInt("a"));
    assertEquals("two", config.getRequired("b"));
    assertEquals(List.of("x", "y"), config.getList("list", List.of()));
  }

  @Test
  void reportsMissingInvalidAndUnsafeYaml() {
    assertThrows(
        LitheConfigException.class, () -> YamlConfigSources.file(tempDir.resolve("none.yaml")));

    LitheConfigException invalid =
        assertThrows(LitheConfigException.class, () -> YamlConfigSources.yaml("a: [unclosed"));
    assertEquals(LitheConfigException.Reason.SOURCE_LOAD_FAILED, invalid.reason());

    LitheConfigException root =
        assertThrows(LitheConfigException.class, () -> YamlConfigSources.yaml("- not-a-map"));
    assertEquals(LitheConfigException.Reason.SOURCE_LOAD_FAILED, root.reason());

    LitheConfigException unsafe =
        assertThrows(
            LitheConfigException.class, () -> YamlConfigSources.yaml("x: !!java.io.File [/tmp]"));
    assertEquals(LitheConfigException.Reason.SOURCE_LOAD_FAILED, unsafe.reason());

    LitheConfigException nullKey =
        assertThrows(LitheConfigException.class, () -> YamlConfigSources.yaml("?\n: value"));
    assertEquals(LitheConfigException.Reason.SOURCE_LOAD_FAILED, nullKey.reason());
  }
}
