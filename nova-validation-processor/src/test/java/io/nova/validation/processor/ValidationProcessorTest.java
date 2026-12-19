package io.nova.validation.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ValidationProcessorTest {

  @TempDir Path tempDir;

  @Test
  void generatesValidatorThatRejectsInvalidValues() throws Exception {
    Path src = tempDir.resolve("src");
    Path record =
        write(
            src,
            "com/example/UserRequest.java",
            """
        package com.example;
        import io.nova.validation.*;
        public record UserRequest(
            @NotBlank(message="用户名不能为空") @Size(min=3,max=10) String username,
            @Pattern(regexp="^1[3-9]\\\\d{9}$", message="手机号格式不正确") String phone,
            @Min(value=1) int age) {}
        """);

    CompileResult result = compile(List.of(record), tempDir.resolve("out"));
    assertTrue(result.success(), result.diagnostics().getDiagnostics().toString());

    Path generated = result.classes().getParent().resolve("generated");
    assertTrue(Files.exists(generated.resolve("com/example/UserRequestValidator.java")));

    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {result.classes().toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> validator = loader.loadClass("com.example.UserRequestValidator");
      Class<?> requestType = loader.loadClass("com.example.UserRequest");
      var validate = validator.getMethod("validate", requestType);

      Object valid =
          requestType
              .getConstructor(String.class, String.class, int.class)
              .newInstance("alice", "13800138000", 20);
      validate.invoke(null, valid);

      Object blankName =
          requestType
              .getConstructor(String.class, String.class, int.class)
              .newInstance("", "13800138000", 20);
      var ex =
          assertThrows(
              java.lang.reflect.InvocationTargetException.class,
              () -> validate.invoke(null, blankName));
      assertEquals("用户名不能为空", ex.getCause().getMessage());

      Object badPhone =
          requestType
              .getConstructor(String.class, String.class, int.class)
              .newInstance("alice", "123", 20);
      var ex2 =
          assertThrows(
              java.lang.reflect.InvocationTargetException.class,
              () -> validate.invoke(null, badPhone));
      assertEquals("手机号格式不正确", ex2.getCause().getMessage());
    }
  }

  @Test
  void generatedValidatorIsReferencedByAotRoutes() throws Exception {
    Path src = tempDir.resolve("src");
    Path record =
        write(
            src,
            "com/example/Req.java",
            """
        package com.example;
        import io.nova.validation.*;
        public record Req(@NotBlank String name) {}
        """);
    Path controller =
        write(
            src,
            "com/example/C.java",
            """
        package com.example;
        import io.nova.aot.*;
        import io.nova.common.HttpMethod;
        import io.nova.validation.Valid;
        @Controller("/api")
        public class C {
          @Route(method=HttpMethod.POST, path="/echo")
          public String echo(@Body @Valid Req req) { return req.name(); }
        }
        """);

    CompileResult result = compile(List.of(record, controller), tempDir.resolve("aot-out"));
    assertTrue(result.success(), result.diagnostics().getDiagnostics().toString());
    Path generated = result.classes().getParent().resolve("generated");
    String routes = Files.readString(generated.resolve("com/example/C_NovaRoutes.java"));
    assertTrue(routes.contains("com.example.ReqValidator.validate"), routes);
    assertFalse(routes.contains("java.lang.reflect"), routes);
  }

  private Path write(Path root, String relative, String content) throws Exception {
    Path file = root.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content, StandardCharsets.UTF_8);
    return file;
  }

  private CompileResult compile(List<Path> sources, Path workDir) throws Exception {
    Path classes = workDir.resolve("classes");
    Path generated = workDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new ArrayList<>();
      for (Path source : sources) {
        manager.getJavaFileObjects(source.toFile()).forEach(units::add);
      }
      String classpath = System.getProperty("java.class.path");
      JavaCompiler.CompilationTask task =
          compiler.getTask(
              null,
              manager,
              diagnostics,
              List.of(
                  "-classpath", classpath, "-d", classes.toString(), "-s", generated.toString()),
              null,
              units);
      task.setProcessors(
          List.of(new ValidationProcessor(), new io.nova.aot.processor.AotProcessor()));
      success = task.call();
    }
    return new CompileResult(success, diagnostics, classes);
  }

  private record CompileResult(
      boolean success, DiagnosticCollector<JavaFileObject> diagnostics, Path classes) {}
}
