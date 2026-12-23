package io.lithe.aot.processor;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.aot.AotRegistry;
import io.lithe.aot.LitheAotException;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AotProcessorEdgeTest {

  @TempDir Path tempDir;

  private record Result(boolean success, String diagnostics, Path classes, Path generated) {}

  private Result compile(String relative, String source) throws Exception {
    Path src = tempDir.resolve("src");
    Path file = src.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.writeString(file, source, StandardCharsets.UTF_8);
    Path work = tempDir.resolve("work-" + System.nanoTime());
    Path classes = work.resolve("classes");
    Path generated = work.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new ArrayList<>();
      List<Path> allSources = Files.walk(src).filter(f -> f.toString().endsWith(".java")).toList();
      for (Path sourceFile : allSources) {
        manager.getJavaFileObjects(sourceFile.toFile()).forEach(units::add);
      }
      List<String> options =
          List.of("-classpath", classpath(), "-d", classes.toString(), "-s", generated.toString());
      JavaCompiler.CompilationTask task =
          compiler.getTask(null, manager, diagnostics, options, null, units);
      task.setProcessors(List.of(new AotProcessor()));
      success = task.call();
    }
    StringBuilder text = new StringBuilder();
    for (Diagnostic<?> d : diagnostics.getDiagnostics()) {
      text.append(d.getMessage(null)).append('\n');
    }
    return new Result(success, text.toString(), classes, generated);
  }

  private static String classpath() throws Exception {
    List<Class<?>> types =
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
            io.lithe.data.DataAccess.class);
    StringBuilder cp = new StringBuilder();
    for (Class<?> type : types) {
      if (cp.length() > 0) cp.append(File.pathSeparatorChar);
      cp.append(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()));
    }
    return cp.toString();
  }

  private void assertFails(String source, String messageFragment) throws Exception {
    Result result = compile("com/example/Bad.java", source);
    assertFalse(result.success(), "expected failure: " + result.diagnostics());
    assertTrue(
        result.diagnostics().contains(messageFragment),
        "expected '" + messageFragment + "' in: " + result.diagnostics());
  }

  @Test
  void generatesBeansForRecordsQualifiersGenericsAndLifecycle() throws Exception {
    String source =
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.di.Qualifier;
        @Component
        public class Sample {
          public interface Dep {}
          @Component public record DepImpl(String name) implements Dep {}
          public static class Generic<T> {}
          @Component public static class Consumer {
            private final Dep dep;
            public Consumer(@Qualifier("dep") Dep dep, Generic<String> generic) {
              this.dep = dep;
            }
            @PostConstruct public void init() {}
            @PreDestroy public void destroy() {}
          }
        }
        """;
    Result result = compile("com/example/Sample.java", source);
    assertTrue(result.success(), result.diagnostics());
    Path generatedDir = result.generated().resolve("com/example");
    StringBuilder beans = new StringBuilder();
    try (var stream = Files.list(generatedDir)) {
      for (Path f :
          stream.filter(p -> p.toString().endsWith("_LitheBeanDefinition.java")).toList()) {
        beans.append(Files.readString(f));
      }
    }
    String bean = beans.toString();
    assertTrue(
        Files.list(generatedDir)
                .filter(p -> p.toString().endsWith("_LitheBeanDefinition.java"))
                .count()
            >= 3);
    assertTrue(bean.contains("getBean("), bean);
    assertTrue(bean.contains("dep"), bean);
    assertTrue(bean.contains("TypeRef"), bean);
    assertTrue(bean.contains(".init("), bean);
    assertTrue(bean.contains(".destroy("), bean);
    assertEquals(true, Files.exists(result.classes().resolve("META-INF/lithe/aot/beans.index")));
  }

  @Test
  void reportsBeanDefinitionErrors() throws Exception {
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public interface Bad {}
        """,
        "can only be applied to classes or records");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public abstract class Bad {}
        """,
        "must not be abstract");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        public class Bad { @Component private static class Inner {} }
        """,
        "must not be private");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad {
          public Bad() {}
          @Autowired public Bad(String s) {}
          @Autowired public Bad(int i) {}
        }
        """,
        "multiple @Autowired constructors");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad {
          public Bad() {}
          public Bad(String s) {}
        }
        """,
        "must have a single constructor");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad { @Autowired private Bad() {} }
        """,
        "constructor must not be private");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad { public Bad(int x) {} }
        """,
        "unsupported constructor parameter type");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.di.Qualifier;
        @Component public class Bad {
          public Bad(@Qualifier("q") java.util.List<String> x) {}
        }
        """,
        "qualified generic constructor injection");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad {
          public Bad(java.util.List<?> x) {}
        }
        """,
        "wildcard generic injection");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad {
          @PostConstruct private void init() {}
        }
        """,
        "no-arg and void");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @Component public class Bad {
          @PostConstruct void a() {}
          @PostConstruct void b() {}
        }
        """,
        "multiple @PostConstruct");
  }

  @Test
  void reportsRouteAndControllerErrors() throws Exception {
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        public class Bad {
          @GetMapping("/x")
          public String x() { return ""; }
        }
        """,
        "must be declared inside a @RestController");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("api") public class Bad {
          @GetMapping("/x")
          public String x() { return ""; }
        }
        """,
        "must start with '/'");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @GetMapping("x")
          public String x() { return ""; }
        }
        """,
        "mapping path must start with '/'");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @GetMapping("/x")
          private String x() { return ""; }
        }
        """,
        "must be non-private and non-static");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @GetMapping("/x")
          public String x(@RequestParam("a") @RequestHeader("b") String v) { return v; }
        }
        """,
        "at most one binding annotation");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @GetMapping("/x")
          public String x(String v) { return v; }
        }
        """,
        "requires @PathVariable");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @PostMapping("/x")
          public String x(@RequestBody int v) { return ""; }
        }
        """,
        "@RequestBody parameter must be a declared type");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @PostMapping("/x")
          public String x(@RequestBody java.util.List<?> v) { return ""; }
        }
        """,
        "wildcard @RequestBody type");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @GetMapping("/x")
          public String x(@RequestParam("d") java.util.Date d) { return ""; }
        }
        """,
        "unsupported route parameter type");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        @RestController("/api") public class Bad {
          @GetMapping("/x")
          public String x(@RequestParam(value = "n", required = false) int n) { return ""; }
        }
        """,
        "requires defaultValue or required=true");
  }

  @Test
  void generatesTransactionalProxyAndBeanDefinition() throws Exception {
    String source =
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class TxService {
          @Transactional(
              propagation = TransactionPropagation.REQUIRES_NEW,
              isolation = TransactionIsolation.READ_COMMITTED,
              readOnly = true,
              timeoutMillis = 500,
              rollbackFor = IllegalStateException.class,
              noRollbackFor = IllegalArgumentException.class)
          public void first() {}
          @Transactional
          public String second(String value) { return value; }
          public String plain() { return "plain"; }
        }
        """;
    Result result = compile("com/example/TxService.java", source);
    assertTrue(result.success(), result.diagnostics());
    String proxy =
        Files.readString(result.generated().resolve("com/example/TxService_LitheTxProxy.java"));
    assertTrue(proxy.contains("extends com.example.TxService"), proxy);
    assertTrue(proxy.contains("litheTxDataAccess"), proxy);
    assertTrue(proxy.contains("TransactionSupport.execute"), proxy);
    assertTrue(proxy.contains("TransactionPropagation.REQUIRES_NEW"), proxy);
    assertTrue(proxy.contains("TransactionIsolation.READ_COMMITTED"), proxy);
    assertTrue(proxy.contains(".readOnly(true)"), proxy);
    assertTrue(proxy.contains("Duration.ofMillis(500)"), proxy);
    assertTrue(proxy.contains("IllegalStateException.class"), proxy);
    assertTrue(proxy.contains("IllegalArgumentException.class"), proxy);
    assertTrue(proxy.contains("super.second(value)"), proxy);
    assertFalse(proxy.contains("plain()"), proxy);
    String definition =
        Files.readString(
            result.generated().resolve("com/example/TxService_LitheBeanDefinition.java"));
    assertTrue(definition.contains("new TxService_LitheTxProxy("), definition);
    assertTrue(definition.contains("factory.getBean(io.lithe.data.DataAccess.class)"), definition);
  }

  @Test
  void generatesQualifiedDataAccessLookupForTransactionalDataSource() throws Exception {
    String source =
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class AuditService {
          @Transactional(dataSource = "audit")
          public void audit() {}
        }
        """;
    Result result = compile("com/example/AuditService.java", source);
    assertTrue(result.success(), result.diagnostics());
    String definition =
        Files.readString(
            result.generated().resolve("com/example/AuditService_LitheBeanDefinition.java"));
    assertTrue(
        definition.contains("factory.getBean(io.lithe.data.DataAccess.class, \"audit\")"),
        definition);
  }

  @Test
  void reportsInconsistentTransactionalDataSource() throws Exception {
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class Bad {
          @Transactional(dataSource = "primary")
          public void one() {}
          @Transactional(dataSource = "audit")
          public void two() {}
        }
        """,
        "dataSource must be consistent");
  }

  @Test
  void reportsTransactionalProxyErrors() throws Exception {
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public final class Bad {
          @Transactional public void work() {}
        }
        """,
        "requires a non-final bean class");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class Bad {
          @Transactional private void work() {}
        }
        """,
        "cannot be applied to a private method");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class Bad {
          @Transactional public static void work() {}
        }
        """,
        "cannot be applied to a static method");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class Bad {
          @Transactional public final void work() {}
        }
        """,
        "must not be final or native");
    assertFails(
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.data.*;
        @Component
        public class Bad {
          @Transactional(timeoutMillis = 0) public void work() {}
        }
        """,
        "timeoutMillis must be positive or -1");
    assertFails(
        """
        package com.example;
        import io.lithe.data.*;
        @Transactional
        public class Bad {
          public void work() {}
        }
        """,
        "@Transactional requires a @Component/@Service/@Repository/@RestController bean class");
  }

  @Test
  void generatesRoutesForAllBindingTypes() throws Exception {
    Path extra = tempDir.resolve("src/com/example/ReqValidator.java");
    Files.createDirectories(extra.getParent());
    Files.writeString(
        extra,
        """
        package com.example;
        public final class ReqValidator {
          public static void validate(Good.Req value) {}
        }
        """,
        StandardCharsets.UTF_8);
    String source =
        """
        package com.example;
        import io.lithe.aot.*;
        import io.lithe.common.HttpMethod;
        import io.lithe.web.RequestContext;
        import io.lithe.web.ResponseContext;
        import io.lithe.validation.Valid;
        @RestController("/api")
        public class Good {
          public record Req(@io.lithe.validation.NotBlank String name) {}
          @GetMapping("/x")
          public String x(
              @PathVariable("p") String p,
              @RequestParam("i") int i,
              @RequestParam("l") Long l,
              @RequestParam("d") double d,
              @RequestParam("b") Boolean b,
              @RequestParam(value = "o", required = false) String o,
              @RequestParam(value = "oi", required = false) Integer oi,
              @RequestParam(value = "di", defaultValue = "42") int di,
              @RequestParam(value = "ds", defaultValue = "def") String ds,
              @RequestHeader("h") String h,
              RequestContext request,
              ResponseContext response) {
            return p;
          }
          @PostMapping("/list")
          public Object list(@RequestBody java.util.List<String> names) { return names; }
          @PostMapping("/v")
          public Object valid(@RequestBody @Valid Req req) { return req; }
        }
        """;
    Result result = compile("com/example/Good.java", source);
    assertTrue(result.success(), result.diagnostics());
    String routes =
        Files.readString(result.generated().resolve("com/example/Good_LitheRoutes.java"));
    assertTrue(routes.contains("AotBindings.requiredInt"), routes);
    assertTrue(routes.contains("AotBindings.longOr"), routes);
    assertTrue(routes.contains("AotBindings.requiredDouble"), routes);
    assertTrue(routes.contains("AotBindings.booleanOr"), routes);
    assertTrue(routes.contains("AotBindings.stringOr"), routes);
    assertTrue(routes.contains("AotBindings.integerOr"), routes);
    assertTrue(routes.contains("TypeRef"), routes);
    assertTrue(routes.contains("ReqValidator.validate"), routes);
  }

  @Test
  void registryReportsMissingAndCorruptIndexes() throws Exception {
    Path classes = tempDir.resolve("idx");
    Path indexDir = classes.resolve("META-INF/lithe/aot");
    Files.createDirectories(indexDir);
    Files.writeString(
        indexDir.resolve("beans.index"), "com.example.MissingBean\n", StandardCharsets.UTF_8);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, null)) {
      assertThrows(LitheAotException.class, () -> AotRegistry.load(loader));
    }
    Files.writeString(indexDir.resolve("beans.index"), "", StandardCharsets.UTF_8);
    Files.writeString(
        indexDir.resolve("routes.index"), "com.example.MissingRoutes\n", StandardCharsets.UTF_8);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, null)) {
      assertThrows(LitheAotException.class, () -> AotRegistry.load(loader));
    }
    Path empty = tempDir.resolve("empty-index");
    Files.createDirectories(empty);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {empty.toUri().toURL()}, null)) {
      AotRegistry registry = AotRegistry.load(loader);
      assertTrue(registry.beanDefinitions().isEmpty());
      assertTrue(registry.routeRegistrars().isEmpty());
    }
  }
}
