package io.lithe.aot.processor;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.aot.AotRegistry;
import java.io.File;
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

class AotProcessorMoreTest {

  @TempDir Path tempDir;

  private record Result(boolean success, String diagnostics, Path generated) {}

  private Result compile(String source) throws Exception {
    Path src = tempDir.resolve("src/com/example");
    Files.createDirectories(src);
    Path file = src.resolve("All.java");
    Files.writeString(file, source, StandardCharsets.UTF_8);
    Path work = tempDir.resolve("work-" + System.nanoTime());
    Path classes = work.resolve("classes");
    Path generated = work.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    StringBuilder cp = new StringBuilder();
    for (Class<?> type :
        List.of(
            AotRegistry.class,
            io.lithe.aot.Component.class,
            io.lithe.di.BeanFactory.class,
            io.lithe.web.RequestContext.class,
            io.lithe.web.ResponseContext.class,
            io.lithe.common.HttpMethod.class,
            io.lithe.json.TypeRef.class,
            io.lithe.validation.Valid.class,
            io.lithe.aot.AotRouteRegistrar.class,
            io.lithe.router.Router.class,
            io.lithe.data.Transactional.class,
            io.lithe.data.DataAccess.class)) {
      if (cp.length() > 0) cp.append(File.pathSeparatorChar);
      cp.append(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()));
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fm =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new ArrayList<>();
      fm.getJavaFileObjects(file.toFile()).forEach(units::add);
      var task =
          compiler.getTask(
              null,
              fm,
              diagnostics,
              List.of(
                  "-classpath",
                  cp.toString(),
                  "-d",
                  classes.toString(),
                  "-s",
                  generated.toString()),
              null,
              units);
      task.setProcessors(List.of(new AotProcessor()));
      success = task.call();
    }
    StringBuilder text = new StringBuilder();
    diagnostics.getDiagnostics().forEach(d -> text.append(d.getMessage(null)).append('\n'));
    return new Result(success, text.toString(), generated);
  }

  private String generatedText(Path generated, String prefix) throws Exception {
    StringBuilder out = new StringBuilder();
    try (var files = Files.walk(generated)) {
      for (Path p : files.filter(f -> f.getFileName().toString().startsWith(prefix)).toList()) {
        out.append(Files.readString(p));
      }
    }
    return out.toString();
  }

  @Test
  void generatesBeanOptionsEscapesAndRouteEdgeCases() throws Exception {
    String bs = "\\\\";
    String quote = "\\\"";
    String nl = "\\n";
    String tab = "\\t";
    String cr = "\\r";
    String escaped = "n" + bs + "q" + quote + "x" + nl + "y" + tab + "z" + cr + "w";
    String source =
        "package com.example;\n"
            + "import io.lithe.aot.*;\n"
            + "import io.lithe.common.HttpMethod;\n"
            + "import io.lithe.validation.Valid;\n"
            + "@Component(name = \""
            + escaped
            + "\", qualifiers = \"q"
            + quote
            + "1\", lazy = true,\n"
            + "    order = 3, dependsOn = \"dep\")\n"
            + "class OptionsBean {}\n"
            + "@Component(name = \"dep\") class DepBean {}\n"
            + "@Component record RecordBean(String value) {}\n"
            + "@RestController class EmptyController {}\n"
            + "@RestController class RootController {\n"
            + "  @GetMapping\n"
            + "  void root() {}\n"
            + "}\n"
            + "@RestController(\"/api\") class BaseOnly {\n"
            + "  @GetMapping\n"
            + "  void base() {}\n"
            + "}\n"
            + "@RestController class Prefixed {\n"
            + "  @GetMapping(\"/x\")\n"
            + "  void x() {}\n"
            + "}\n"
            + "@RestController(\"/api\") class ValidPrimitive {\n"
            + "  @GetMapping(\"/v\")\n"
            + "  void v(@RequestParam(\"i\") @Valid int i) {}\n"
            + "}\n"
            + "class intValidator {\n"
            + "  static void validate(int value) {}\n"
            + "}\n";
    Result result = compile(source);
    assertTrue(result.success(), result.diagnostics());
    String beans = generatedText(result.generated(), "OptionsBean");
    assertTrue(beans.contains("lazy(true)"), beans);
    assertTrue(beans.contains("order(3)"), beans);
    assertTrue(beans.contains("dependsOn(\"dep\")"), beans);
    assertTrue(beans.contains(".qualifier("), beans);
    assertTrue(generatedText(result.generated(), "Prefixed").contains("\"/x\""));
    assertTrue(generatedText(result.generated(), "RootController").contains("\"/\""));
    assertTrue(generatedText(result.generated(), "BaseOnly").contains("\"/api\""));
    assertTrue(
        generatedText(result.generated(), "ValidPrimitive").contains("intValidator.validate"),
        generatedText(result.generated(), "ValidPrimitive"));
  }
}
