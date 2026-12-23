package io.lithe.validation.processor;

import static org.junit.jupiter.api.Assertions.*;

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

class ValidationEscapesTest {

  @TempDir Path tempDir;

  @Test
  void escapesQuotesBackslashesAndControlCharactersInMessages() throws Exception {
    Path src = tempDir.resolve("src/com/example");
    Files.createDirectories(src);
    Path file = src.resolve("Esc.java");
    Files.writeString(
        file,
        """
        package com.example;
        import io.lithe.validation.*;
        public record Esc(@NotBlank(message = "q\\\\b\\\"n\\r\\t") String value) {}
        """,
        StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes");
    Path generated = tempDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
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
                  "-classpath",
                  System.getProperty("java.class.path"),
                  "-d",
                  classes.toString(),
                  "-s",
                  generated.toString()),
              null,
              fm.getJavaFileObjects(file.toFile()));
      task.setProcessors(List.of(new ValidationProcessor()));
      success = task.call();
    }
    assertTrue(success, diagnostics.getDiagnostics().toString());
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> type = loader.loadClass("com.example.Esc");
      Class<?> validator = loader.loadClass("com.example.EscValidator");
      var ex =
          assertThrows(
              java.lang.reflect.InvocationTargetException.class,
              () ->
                  validator
                      .getMethod("validate", type)
                      .invoke(null, type.getConstructor(String.class).newInstance(" ")));
      assertEquals("q" + "\\" + "b" + "\"" + "n\r\t", ex.getCause().getMessage());
    }
  }
}
