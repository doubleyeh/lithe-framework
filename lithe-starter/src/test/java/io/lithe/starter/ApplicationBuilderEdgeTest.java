package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import io.lithe.di.BeanDefinition;
import io.lithe.http.HttpServerConfig;
import io.lithe.json.jackson.JacksonJsonCodec;
import io.lithe.router.RouteDefinition;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ApplicationBuilderEdgeTest {

  private static HttpServerConfig cfg() {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .shutdownTimeout(Duration.ofSeconds(1))
        .build();
  }

  @Test
  void registersAllHttpMethodsAndBeans() throws Exception {
    Application app =
        Lithe.create()
            .httpServerConfig(cfg())
            .jsonCodec(new JacksonJsonCodec(io.lithe.json.JsonConfig.builder().build()))
            .httpServerProvider(new io.lithe.http.jdk.JdkHttpServerProvider())
            .beans(BeanDefinition.builder(String.class).name("s").creator(f -> "x").build())
            .put("/put", (req, res) -> res.text("put"))
            .patch("/patch", (req, res) -> res.text("patch"))
            .delete("/delete", (req, res) -> res.text("delete"))
            .options("/options", (req, res) -> res.text("options"))
            .head("/head", (req, res) -> res.text(""))
            .build();
    app.start();
    try {
      int port = app.port();
      HttpClient client = HttpClient.newHttpClient();
      for (String[] pair :
          new String[][] {
            {"PUT", "/put"}, {"PATCH", "/patch"}, {"DELETE", "/delete"}, {"OPTIONS", "/options"}
          }) {
        HttpResponse<String> response =
            client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + pair[1]))
                    .method(pair[0], HttpRequest.BodyPublishers.noBody())
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
      }
      HttpResponse<String> head =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/head"))
                  .method("HEAD", HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, head.statusCode());
    } finally {
      app.stop();
    }
  }

  @Test
  void rejectsDuplicateRouteIdsAndNullOptions() {
    ApplicationBuilder builder = Lithe.create();
    RouteDefinition def = new RouteDefinition(HttpMethod.GET, "/x", "same");
    builder.route(def, (req, res) -> {});
    assertThrows(IllegalArgumentException.class, () -> builder.route(def, (req, res) -> {}));
    assertThrows(
        NullPointerException.class, () -> Lithe.create().beans((BeanDefinition<?>[]) null));
    assertThrows(NullPointerException.class, () -> Lithe.create().httpServerProvider(null));
    assertThrows(NullPointerException.class, () -> Lithe.create().jsonCodec(null));
  }

  @Test
  void startConvenienceStartsAndStops() {
    Application app =
        Lithe.create().httpServerConfig(cfg()).get("/hello", (req, res) -> res.text("hi")).start();
    try {
      assertTrue(app.port() > 0);
    } finally {
      app.stop();
    }
  }
}
