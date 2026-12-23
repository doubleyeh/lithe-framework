package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.config.Config;
import io.lithe.config.ConfigMetadata;
import io.lithe.config.ConfigPropertyMetadata;
import io.lithe.config.ConfigSources;
import io.lithe.config.Min;
import io.lithe.config.NotBlank;
import io.lithe.config.processor.ConfigMetadataProcessor;
import io.lithe.config.yaml.YamlConfigSources;
import io.lithe.di.BeanDefinition;
import io.lithe.http.HttpServerConfig;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StarterConfigExtensionsIntegrationTest {

  @TempDir Path tempDir;

  record AppSettings(String greeting, @Min(1) int retries, @NotBlank String name) {}

  static class GreetingBean {
    final Config config;

    GreetingBean(Config config) {
      this.config = config;
    }
  }

  @Test
  void loadsYamlThroughApplicationDiAndRecordBinding() throws Exception {
    Path yaml = tempDir.resolve("application.yaml");
    Files.writeString(
        yaml,
        """
        app:
          greeting: hello
          name: lithe
          retries: 2
        """,
        StandardCharsets.UTF_8);
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.defaults(
                    Map.of("app.greeting", "default", "app.name", "default", "app.retries", "1")))
            .addSource(YamlConfigSources.file(yaml))
            .addSource(ConfigSources.programmatic(Map.of("app.retries", "7")))
            .build();
    AtomicReference<Application> ref = new AtomicReference<>();
    Application app =
        Lithe.create()
            .config(config)
            .httpServerConfig(
                HttpServerConfig.builder()
                    .host("127.0.0.1")
                    .port(0)
                    .shutdownTimeout(Duration.ofSeconds(2))
                    .build())
            .bean(BeanDefinition.builder(GreetingBean.class).build())
            .get(
                "/settings",
                (req, res) -> {
                  AppSettings settings = ref.get().config().bind(AppSettings.class, "app");
                  GreetingBean bean = ref.get().context().beanFactory().getBean(GreetingBean.class);
                  res.json(
                      Map.of(
                          "greeting", settings.greeting(),
                          "retries", settings.retries(),
                          "name", settings.name(),
                          "sameConfig", bean.config == ref.get().config()));
                })
            .build();
    ref.set(app);
    app.start();
    try {
      assertSame(config, app.config());
      assertEquals("hello", app.config().getRequired("app.greeting"));
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/settings"))
                      .GET()
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      assertTrue(response.body().contains("\"greeting\":\"hello\""));
      assertTrue(response.body().contains("\"retries\":7"));
      assertTrue(response.body().contains("\"name\":\"lithe\""));
      assertTrue(response.body().contains("\"sameConfig\":true"));
    } finally {
      app.stop();
    }
  }

  @Test
  void generatedMetadataMatchesYamlConfigAndRuntimeBinding() throws Exception {
    Path yaml = tempDir.resolve("metadata.yaml");
    Files.writeString(
        yaml,
        """
        app:
          greeting: hello
          retries: 3
          max-size: 5
        """,
        StandardCharsets.UTF_8);
    Config config = Config.builder().addSource(YamlConfigSources.file(yaml)).build();

    Path sourceDir = tempDir.resolve("src/com/example");
    Files.createDirectories(sourceDir);
    Path sourceFile = sourceDir.resolve("YamlAppConfig.java");
    Files.writeString(
        sourceFile,
        """
        package com.example;

        import io.lithe.config.ConfigObject;
        import io.lithe.config.ConfigProperty;
        import io.lithe.config.Min;

        @ConfigObject(prefix = "app")
        public record YamlAppConfig(
            @ConfigProperty(defaultValue = "hi") String greeting,
            @Min(1) int retries,
            int maxSize) {}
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
    assertNotNull(compiler);
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      JavaCompiler.CompilationTask task =
          compiler.getTask(
              null,
              fileManager,
              diagnostics,
              List.of(
                  "-classpath", classpath, "-d", classes.toString(), "-s", generated.toString()),
              null,
              fileManager.getJavaFileObjects(sourceFile.toFile()));
      task.setProcessors(List.of(new ConfigMetadataProcessor()));
      success = task.call();
    }
    assertTrue(success, diagnostics.toString());

    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> metadataClass =
          Class.forName("com.example.YamlAppConfigConfigMetadata", true, loader);
      ConfigMetadata metadata = (ConfigMetadata) metadataClass.getField("INSTANCE").get(null);
      assertEquals("com.example.YamlAppConfig", metadata.typeName());
      assertEquals("app", metadata.prefix());
      List<ConfigPropertyMetadata> properties = metadata.properties();
      assertEquals(3, properties.size());
      assertEquals("app.greeting", properties.get(0).key());
      assertEquals("hi", properties.get(0).defaultValue());
      assertEquals("app.retries", properties.get(1).key());
      assertEquals(1L, properties.get(1).min());
      assertEquals("app.max-size", properties.get(2).key());

      for (ConfigPropertyMetadata property : properties) {
        assertTrue(config.contains(property.key()), property.key());
      }
      Class<?> recordClass = Class.forName("com.example.YamlAppConfig", true, loader);
      Object bound = config.bind(recordClass, metadata.prefix());
      assertEquals("hello", invoke(bound, "greeting"));
      assertEquals(3, invoke(bound, "retries"));
      assertEquals(5, invoke(bound, "maxSize"));
    }
  }

  private static Object invoke(Object target, String method) throws Exception {
    return target.getClass().getMethod(method).invoke(target);
  }
}
