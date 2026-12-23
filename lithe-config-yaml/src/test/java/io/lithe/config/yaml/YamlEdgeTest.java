package io.lithe.config.yaml;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.config.Config;
import io.lithe.config.ConfigSource;
import io.lithe.config.LitheConfigException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YamlEdgeTest {

  @TempDir Path tempDir;

  record Nested(String name, int count) {}

  record Sample(Nested nested, java.util.List<String> tags, java.util.List<Nested> items) {}

  @Test
  void parsesNestedListsOfMapsAndScalars() {
    String yaml =
        """
        nested:
          name: demo
          count: 2
        tags: [a, b, c]
        empty:
        items:
          - name: one
            count: 1
          - name: two
            count: 2
        ---
        nested:
          count: 5
        """;
    Config config = Config.builder().addSource(YamlConfigSources.yaml(yaml)).build();
    assertEquals("demo", config.get("nested.name", ""));
    assertEquals("5", config.get("nested.count", ""));
    assertEquals("a,b,c", config.get("tags", ""));
    assertEquals("one", config.get("items[0].name", ""));
    assertEquals("2", config.get("items[1].count", ""));
    assertEquals("2", config.get("items[1].count", ""));
    assertEquals("", config.get("empty", ""));
    assertThrows(
        LitheConfigException.class, () -> YamlConfigSources.of("x", 100, "- just\n- list"));
    assertThrows(LitheConfigException.class, () -> YamlConfigSources.of("x", 100, "a: [unclosed"));
    ConfigSource inline = YamlConfigSources.of("inline", 150, "k: v");
    Config merged =
        Config.builder()
            .addSource(YamlConfigSources.of("base", 100, "k: base"))
            .addSource(inline)
            .build();
    assertEquals("v", merged.get("k", ""));
  }

  @Test
  void loadsFilesAndClasspathResources() throws Exception {
    Path file = tempDir.resolve("app.yml");
    Files.writeString(file, "app:\n  name: from-file\n", StandardCharsets.UTF_8);
    Config config = Config.builder().addSource(YamlConfigSources.file(file)).build();
    assertEquals("from-file", config.get("app.name", ""));
    assertThrows(
        LitheConfigException.class, () -> YamlConfigSources.file(tempDir.resolve("missing.yml")));

    Config emptyClasspath =
        Config.builder().addSource(YamlConfigSources.classpath("no-such-resource.yml")).build();
    assertTrue(emptyClasspath.get("app.name").isEmpty());
    assertTrue(YamlConfigSources.classpath("no-such-resource.yml", 300) != null);
  }
}
