package io.lithe.config.processor;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.config.ConfigMetadata;
import io.lithe.config.ConfigPropertyMetadata;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigMetadataEdgeTest {

  @TempDir Path tempDir;

  @Test
  void trimsPrefixHandlesUnderscoresAndQuotesEscapes() throws Exception {
    Path src = tempDir.resolve("src/com/example");
    Files.createDirectories(src);
    Path file = src.resolve("EscapedConfig.java");
    Files.writeString(
        file,
        """
        package com.example;
        import io.lithe.config.ConfigObject;
        import io.lithe.config.ConfigProperty;
        @ConfigObject(prefix = "lithe.app...")
        public record EscapedConfig(
            @ConfigProperty(name = "custom_Key", defaultValue = "a\\\\b\\\"c\\nd\\te") String first_Value,
            @ConfigProperty(required = false) String simple) {}
        """,
        StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes");
    Path generated = tempDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String classpath =
        Path.of(ConfigMetadata.class.getProtectionDomain().getCodeSource().getLocation().toURI())
            .toString();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fm =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      var task =
          compiler.getTask(
              null,
              fm,
              diagnostics,
              List.of(
                  "-classpath", classpath, "-d", classes.toString(), "-s", generated.toString()),
              null,
              fm.getJavaFileObjects(file.toFile()));
      task.setProcessors(List.of(new ConfigMetadataProcessor()));
      success = task.call();
    }
    assertTrue(success, diagnostics.getDiagnostics().toString());
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
      ConfigMetadata metadata =
          (ConfigMetadata)
              Class.forName("com.example.EscapedConfigConfigMetadata", true, loader)
                  .getField("INSTANCE")
                  .get(null);
      assertEquals("lithe.app", metadata.prefix());
      List<ConfigPropertyMetadata> props = metadata.properties();
      assertEquals("custom_Key", props.get(0).key());
      assertEquals("a" + "\\" + "b" + "\"" + "c\n" + "d\te", props.get(0).defaultValue());
      assertEquals("lithe.app.simple", props.get(1).key());
      assertFalse(props.get(1).required());
    }
  }
}
