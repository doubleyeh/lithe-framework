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

class ValidationProcessorEdgeTest {

  @TempDir Path tempDir;

  @Test
  void validatesAllConstraintKindsAndDefaultMessages() throws Exception {
    Path src = tempDir.resolve("src/com/example");
    Files.createDirectories(src);
    Path file = src.resolve("Profile.java");
    Files.writeString(
        file,
        """
        package com.example;
        import io.lithe.validation.*;
        public record Profile(
          @NotNull String id,
          @Min(18) int age,
          @Max(120) Integer maxAge,
          @Size(min = 2, max = 4) String code,
          @Pattern(regexp = "[a-z]+") String lower,
          @Size(min = 2, max = 4, message = "bad length") String name) {}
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
      Class<?> type = loader.loadClass("com.example.Profile");
      Class<?> validator = loader.loadClass("com.example.ProfileValidator");
      var validate = validator.getMethod("validate", type);
      var ctor =
          type.getConstructor(
              String.class, int.class, Integer.class, String.class, String.class, String.class);
      validate.invoke(null, ctor.newInstance("1", 20, 100, "abc", "lower", "ok"));

      assertThrows(
          java.lang.reflect.InvocationTargetException.class,
          () -> validate.invoke(null, ctor.newInstance(null, 20, 100, "abc", "lower", "ok")));
      assertThrows(
          java.lang.reflect.InvocationTargetException.class,
          () -> validate.invoke(null, ctor.newInstance("1", 10, 100, "abc", "lower", "ok")));
      assertThrows(
          java.lang.reflect.InvocationTargetException.class,
          () -> validate.invoke(null, ctor.newInstance("1", 20, 200, "abc", "lower", "ok")));
      assertThrows(
          java.lang.reflect.InvocationTargetException.class,
          () -> validate.invoke(null, ctor.newInstance("1", 20, 100, "a", "lower", "ok")));
      assertThrows(
          java.lang.reflect.InvocationTargetException.class,
          () -> validate.invoke(null, ctor.newInstance("1", 20, 100, "abc", "UPPER", "ok")));
      var ex =
          assertThrows(
              java.lang.reflect.InvocationTargetException.class,
              () -> validate.invoke(null, ctor.newInstance("1", 20, 100, "abc", "lower", "x")));
      assertEquals("bad length", ex.getCause().getMessage());
      assertThrows(
          java.lang.reflect.InvocationTargetException.class,
          () -> validate.invoke(null, new Object[] {null}));
    }
  }

  @Test
  void rejectsConstraintsOnNonRecordTypes() throws Exception {
    Path src = tempDir.resolve("src2/com/example");
    Files.createDirectories(src);
    Path file = src.resolve("Bad.java");
    Files.writeString(
        file,
        """
        package com.example;
        import io.lithe.validation.*;
        public class Bad { @NotBlank String name; }
        """,
        StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes2");
    Path generated = tempDir.resolve("generated2");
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
    assertFalse(success);
    assertTrue(
        diagnostics.getDiagnostics().stream()
            .anyMatch(d -> d.getMessage(null).contains("only supported on records")));
  }
}
