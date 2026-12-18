package io.nova.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.aot.AotRegistry;
import io.nova.aot.processor.AotProcessor;
import io.nova.common.HttpMethod;
import io.nova.di.BeanFactory;
import io.nova.http.HttpServerConfig;
import io.nova.json.TypeRef;
import io.nova.router.RouteDefinition;
import io.nova.web.Handler;
import io.nova.web.RequestContext;
import io.nova.web.ResponseContext;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StarterAotIntegrationTest {

  @TempDir Path tempDir;

  private static HttpServerConfig serverConfig() {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .shutdownTimeout(Duration.ofSeconds(2))
        .build();
  }

  private String compileClasspath() throws Exception {
    Set<String> entries = new LinkedHashSet<>();
    for (Class<?> type :
        List.of(
            AotRegistry.class,
            BeanFactory.class,
            RouteDefinition.class,
            Handler.class,
            HttpMethod.class,
            RequestContext.class,
            ResponseContext.class,
            TypeRef.class)) {
      entries.add(
          Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
    }
    return String.join(File.pathSeparator, entries);
  }

  private record CompileResult(
      boolean success, DiagnosticCollector<JavaFileObject> diagnostics, Path classes) {}

  private CompileResult compile(List<Path> sources, Path workDir) throws Exception {
    Path classes = workDir.resolve("classes");
    Path generated = workDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler);
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new ArrayList<>();
      for (Path source : sources) {
        fileManager.getJavaFileObjects(source.toFile()).forEach(units::add);
      }
      JavaCompiler.CompilationTask task =
          compiler.getTask(
              null,
              fileManager,
              diagnostics,
              List.of(
                  "-classpath",
                  compileClasspath(),
                  "-d",
                  classes.toString(),
                  "-s",
                  generated.toString()),
              null,
              units);
      task.setProcessors(List.of(new AotProcessor()));
      success = task.call();
    }
    return new CompileResult(success, diagnostics, classes);
  }

  private Path write(Path root, String relative, String content) throws Exception {
    Path file = root.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content, StandardCharsets.UTF_8);
    return file;
  }

  @Test
  void generatesBeansRoutesAndNativeMetadataThenServesRealRequests() throws Exception {
    Path src = tempDir.resolve("src");
    Path service =
        write(
            src,
            "com/example/aot/GreetingService.java",
            """
            package com.example.aot;
            import io.nova.aot.Component;
            @Component
            public class GreetingService {
              public String greet(String name) {
                return "hello " + name;
              }
            }
            """);
    Path dto =
        write(
            src,
            "com/example/aot/EchoRequest.java",
            """
            package com.example.aot;
            public record EchoRequest(String value) {}
            """);
    Path controller =
        write(
            src,
            "com/example/aot/HelloController.java",
            """
            package com.example.aot;
            import io.nova.aot.Body;
            import io.nova.aot.Controller;
            import io.nova.aot.Header;
            import io.nova.aot.PathParam;
            import io.nova.aot.QueryParam;
            import io.nova.aot.Route;
            import io.nova.common.HttpMethod;
            import java.util.Map;
            @Controller("/api")
            public class HelloController {
              private final GreetingService service;
              public HelloController(GreetingService service) {
                this.service = service;
              }
              @Route(method = HttpMethod.GET, path = "/hello/{name}")
              public Map<String, Object> hello(
                  @PathParam("name") String name,
                  @QueryParam("punct") String punct,
                  @Header("X-Tag") String tag) {
                return Map.of(
                    "message", service.greet(name) + (punct == null ? "" : punct),
                    "tag", tag == null ? "" : tag);
              }
              @Route(method = HttpMethod.GET, path = "/number/{n}")
              public Map<String, Object> number(@PathParam("n") int n) {
                return Map.of("n", n);
              }
              @Route(method = HttpMethod.POST, path = "/echo")
              public Map<String, Object> echo(@Body EchoRequest body) {
                return Map.of("value", body.value());
              }
            }
            """);
    CompileResult result = compile(List.of(service, dto, controller), tempDir.resolve("ok"));
    assertTrue(result.success(), result.diagnostics().toString());
    Path classes = result.classes();
    assertTrue(Files.exists(classes.resolve("META-INF/nova/aot/beans.index")));
    assertTrue(Files.exists(classes.resolve("META-INF/nova/aot/routes.index")));
    Path reflectConfig =
        classes.resolve("META-INF/native-image/io.nova/nova-aot/reflect-config.json");
    assertTrue(Files.exists(reflectConfig));
    String reflectJson = Files.readString(reflectConfig);
    assertTrue(reflectJson.contains("com.example.aot.GreetingService"));
    assertTrue(reflectJson.contains("com.example.aot.HelloController"));
    assertTrue(reflectJson.contains("com.example.aot.EchoRequest"));

    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
      AotRegistry registry = AotRegistry.load(loader);
      assertEquals(2, registry.beanDefinitions().size());
      assertEquals(1, registry.routeRegistrars().size());

      Application app = Nova.create().httpServerConfig(serverConfig()).aot(registry).build();
      app.start();
      try {
        int port = app.port();
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> hello =
            client.send(
                HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/hello/nova?punct=!"))
                    .header("X-Tag", "tag")
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, hello.statusCode());
        assertTrue(hello.body().contains("\"message\":\"hello nova!\""));
        assertTrue(hello.body().contains("\"tag\":\"tag\""));

        HttpResponse<String> number =
            client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/number/42"))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, number.statusCode());
        assertTrue(number.body().contains("\"n\":42"));

        HttpResponse<String> badNumber =
            client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/number/abc"))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(400, badNumber.statusCode());
        assertTrue(badNumber.body().contains("\"code\":\"BAD_REQUEST\""));

        HttpResponse<String> echo =
            client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/echo"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"value\":\"generated\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, echo.statusCode());
        assertTrue(echo.body().contains("\"value\":\"generated\""));
      } finally {
        app.stop();
      }
    }
  }

  @Test
  void rejectsUnannotatedControllerParameterAtCompileTime() throws Exception {
    Path bad =
        write(
            tempDir.resolve("src"),
            "com/example/bad/BadController.java",
            """
            package com.example.bad;
            import io.nova.aot.Controller;
            import io.nova.aot.Route;
            import io.nova.common.HttpMethod;
            @Controller("/bad")
            public class BadController {
              @Route(method = HttpMethod.GET, path = "/x")
              public String x(String missing) {
                return "x";
              }
            }
            """);
    CompileResult result = compile(List.of(bad), tempDir.resolve("bad"));
    assertFalse(result.success());
    assertTrue(
        result.diagnostics().getDiagnostics().stream()
            .anyMatch(
                d ->
                    d.getKind() == Diagnostic.Kind.ERROR
                        && d.getMessage(null).contains("requires @PathParam")));
  }
}
