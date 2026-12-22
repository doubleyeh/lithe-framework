package io.nova.aot.processor;

import static org.junit.jupiter.api.Assertions.*;

import io.nova.aot.AotRegistry;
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
            io.nova.aot.Component.class,
            io.nova.di.BeanFactory.class,
            io.nova.web.RequestContext.class,
            io.nova.web.ResponseContext.class,
            io.nova.common.HttpMethod.class,
            io.nova.json.TypeRef.class,
            io.nova.validation.Valid.class,
            io.nova.aot.AotRouteRegistrar.class,
            io.nova.router.Router.class,
            io.nova.data.Transactional.class,
            io.nova.data.DataAccess.class)) {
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
            + "import io.nova.aot.*;\n"
            + "import io.nova.common.HttpMethod;\n"
            + "import io.nova.validation.Valid;\n"
            + "@Component(name = \""
            + escaped
            + "\", qualifiers = \"q"
            + quote
            + "1\", lazy = true,\n"
            + "    order = 3, dependsOn = \"dep\")\n"
            + "class OptionsBean {}\n"
            + "@Component(name = \"dep\") class DepBean {}\n"
            + "@Component record RecordBean(String value) {}\n"
            + "@Controller class EmptyController {}\n"
            + "@Controller class RootController {\n"
            + "  @Route(method = HttpMethod.GET, path = \"\")\n"
            + "  void root() {}\n"
            + "}\n"
            + "@Controller(\"/api\") class BaseOnly {\n"
            + "  @Route(method = HttpMethod.GET, path = \"\")\n"
            + "  void base() {}\n"
            + "}\n"
            + "@Controller class Prefixed {\n"
            + "  @Route(method = HttpMethod.GET, path = \"/x\")\n"
            + "  void x() {}\n"
            + "}\n"
            + "@Controller(\"/api\") class ValidPrimitive {\n"
            + "  @Route(method = HttpMethod.GET, path = \"/v\")\n"
            + "  void v(@QueryParam(\"i\") @Valid int i) {}\n"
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
