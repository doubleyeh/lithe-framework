package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.di.BeanDefinition;
import io.lithe.di.LitheBeanException;
import io.lithe.http.HttpServerConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class StarterDiIntegrationTest {

  static class GreetingService {
    String greet(String name) {
      return "hello " + name;
    }
  }

  @Test
  void assemblesBeanFactoryAndDestroysBeansOnStop() throws Exception {
    List<String> events = new CopyOnWriteArrayList<>();
    AtomicReference<Application> ref = new AtomicReference<>();
    Application app =
        Lithe.create()
            .httpServerConfig(
                HttpServerConfig.builder()
                    .host("127.0.0.1")
                    .port(0)
                    .shutdownTimeout(Duration.ofSeconds(2))
                    .build())
            .bean(
                BeanDefinition.builder(GreetingService.class)
                    .name("greeting")
                    .init(service -> events.add("init"))
                    .destroy(service -> events.add("destroy"))
                    .build())
            .get(
                "/greet",
                (req, res) -> {
                  GreetingService service =
                      ref.get().context().beanFactory().getBean(GreetingService.class);
                  res.text(service.greet(req.queryParam("name")));
                })
            .build();
    ref.set(app);
    app.start();
    try {
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(
                          URI.create("http://127.0.0.1:" + app.port() + "/greet?name=lithe"))
                      .GET()
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      assertEquals("hello lithe", response.body());
      assertEquals(List.of("init"), events);
      Object bean = app.context().beanFactory().getBean(GreetingService.class);
      assertTrue(bean instanceof GreetingService);
    } finally {
      app.stop();
    }
    assertEquals(List.of("init", "destroy"), events);
    LitheBeanException stopped =
        assertThrows(
            LitheBeanException.class,
            () -> app.context().beanFactory().getBean(GreetingService.class));
    assertEquals(LitheBeanException.Reason.CONTAINER_STOPPED, stopped.reason());
  }

  static class BrokenBean {
    BrokenBean() {
      throw new IllegalStateException("broken-bean");
    }
  }

  @Test
  void rollsBackHttpRuntimeWhenBeanInitializationFails() {
    Application app =
        Lithe.create()
            .httpServerConfig(
                HttpServerConfig.builder()
                    .host("127.0.0.1")
                    .port(0)
                    .shutdownTimeout(Duration.ofSeconds(2))
                    .build())
            .bean(BeanDefinition.builder(BrokenBean.class).build())
            .get("/", (req, res) -> res.text("ok"))
            .build();
    assertThrows(io.lithe.core.LitheLifecycleException.class, app::start);
    assertEquals(io.lithe.core.ApplicationState.FAILED, app.state());
    assertThrows(IllegalStateException.class, app::port);
  }
}
