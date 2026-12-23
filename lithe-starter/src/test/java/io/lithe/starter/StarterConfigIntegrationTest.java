package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.config.Config;
import io.lithe.config.ConfigSources;
import io.lithe.di.BeanDefinition;
import io.lithe.http.HttpServerConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class StarterConfigIntegrationTest {

  record AppSettings(String greeting, int retries) {}

  static class SettingsBean {
    final Config config;

    SettingsBean(Config config) {
      this.config = config;
    }
  }

  @Test
  void exposesConfigThroughApplicationDiAndRecordBinding() throws Exception {
    Config config =
        Config.builder()
            .addSource(ConfigSources.defaults(Map.of("app.greeting", "hi", "app.retries", "1")))
            .addSource(ConfigSources.programmatic(Map.of("app.retries", "5")))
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
            .bean(BeanDefinition.builder(SettingsBean.class).build())
            .get(
                "/settings",
                (req, res) -> {
                  AppSettings settings = ref.get().config().bind(AppSettings.class, "app");
                  SettingsBean bean = ref.get().context().beanFactory().getBean(SettingsBean.class);
                  res.json(
                      Map.of(
                          "greeting", settings.greeting(),
                          "retries", settings.retries(),
                          "sameConfig", bean.config == ref.get().config()));
                })
            .build();
    ref.set(app);
    app.start();
    try {
      assertSame(config, app.config());
      assertSame(config, app.context().beanFactory().getBean(Config.class));
      assertEquals(5, app.config().getInt("app.retries", 0));
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/settings"))
                      .GET()
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      assertTrue(response.body().contains("\"greeting\":\"hi\""));
      assertTrue(response.body().contains("\"retries\":5"));
      assertTrue(response.body().contains("\"sameConfig\":true"));
    } finally {
      app.stop();
    }
  }
}
