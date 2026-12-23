package io.lithe.config.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.config.ConfigMetadata;
import io.lithe.config.ConfigPropertyMetadata;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigMetadataProcessorTest {

  @TempDir Path tempDir;

  @Test
  void generatesCompilableMetadataForAnnotatedRecord() throws Exception {
    Path sourceDir = tempDir.resolve("src");
    Path sourceFile = sourceDir.resolve("com/example/AppConfig.java");
    Files.createDirectories(sourceFile.getParent());
    Files.writeString(
        sourceFile,
        """
        package com.example;
        import io.lithe.config.ConfigObject;
        import io.lithe.config.ConfigProperty;
        import io.lithe.config.Max;
        import io.lithe.config.Min;
        import io.lithe.config.NotBlank;
        @ConfigObject(prefix = "lithe.app")
        public record AppConfig(
            @Min(1) @Max(65535) int port,
            @NotBlank String host,
            @ConfigProperty(name = "custom.timeout", defaultValue = "5s") java.time.Duration timeout,
            @ConfigProperty(required = false) String note) {}
        """,
        StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes");
    Path generated = tempDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String classpath =
        Path.of(
                io.lithe.config.ConfigMetadata.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI())
            .toString();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler);
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      var units = fileManager.getJavaFileObjects(sourceFile.toFile());
      JavaCompiler.CompilationTask task =
          compiler.getTask(
              null,
              fileManager,
              diagnostics,
              List.of(
                  "-classpath", classpath,
                  "-d", classes.toString(),
                  "-s", generated.toString()),
              null,
              units);
      task.setProcessors(List.of(new ConfigMetadataProcessor()));
      boolean success = task.call();
      assertTrue(success, diagnostics.toString());
    }
    Path generatedFile = generated.resolve("com/example/AppConfigConfigMetadata.java");
    assertTrue(Files.exists(generatedFile));
    String generatedSource = Files.readString(generatedFile);
    assertTrue(generatedSource.contains("lithe.app.port"));
    assertTrue(generatedSource.contains("custom.timeout"));

    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> metadataClass = Class.forName("com.example.AppConfigConfigMetadata", true, loader);
      ConfigMetadata metadata = (ConfigMetadata) metadataClass.getField("INSTANCE").get(null);
      assertEquals("com.example.AppConfig", metadata.typeName());
      assertEquals("lithe.app", metadata.prefix());
      List<ConfigPropertyMetadata> properties = metadata.properties();
      assertEquals(4, properties.size());

      ConfigPropertyMetadata port = properties.get(0);
      assertEquals("lithe.app.port", port.key());
      assertEquals("port", port.componentName());
      assertEquals("int", port.typeName());
      assertTrue(port.required());
      assertNull(port.defaultValue());
      assertEquals(1L, port.min());
      assertEquals(65535L, port.max());
      assertFalse(port.notBlank());

      ConfigPropertyMetadata host = properties.get(1);
      assertEquals("lithe.app.host", host.key());
      assertTrue(host.notBlank());

      ConfigPropertyMetadata timeout = properties.get(2);
      assertEquals("custom.timeout", timeout.key());
      assertEquals("5s", timeout.defaultValue());

      ConfigPropertyMetadata note = properties.get(3);
      assertEquals("lithe.app.note", note.key());
      assertFalse(note.required());
      assertNull(note.defaultValue());
    }
  }

  @Test
  void rejectsNonRecordConfigObject() throws Exception {
    Path sourceFile = tempDir.resolve("com/example/NotRecord.java");
    Files.createDirectories(sourceFile.getParent());
    Files.writeString(
        sourceFile,
        """
        package com.example;
        import io.lithe.config.ConfigObject;
        @ConfigObject(prefix = "bad")
        public class NotRecord {}
        """,
        StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes");
    Path generated = tempDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String classpath =
        Path.of(
                io.lithe.config.ConfigMetadata.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI())
            .toString();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      var units = fileManager.getJavaFileObjects(sourceFile.toFile());
      JavaCompiler.CompilationTask task =
          compiler.getTask(
              null,
              fileManager,
              diagnostics,
              List.of(
                  "-classpath", classpath,
                  "-d", classes.toString(),
                  "-s", generated.toString()),
              null,
              units);
      task.setProcessors(List.of(new ConfigMetadataProcessor()));
      success = task.call();
    }
    assertFalse(success);
    assertTrue(
        diagnostics.getDiagnostics().stream()
            .anyMatch(
                d ->
                    d.getKind() == Diagnostic.Kind.ERROR && d.getMessage(null).contains("record")));
  }
}
