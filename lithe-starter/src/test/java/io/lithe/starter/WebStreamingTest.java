package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.common.HttpMethod;
import io.lithe.http.HttpServer;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.jdk.JdkHttpServerProvider;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import io.lithe.router.RouteDefinition;
import io.lithe.router.RouteTableBuilder;
import io.lithe.router.Router;
import io.lithe.web.StreamingResponse;
import io.lithe.web.WebApplication;
import java.lang.reflect.Type;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class WebStreamingTest {

  private static final JsonCodec CODEC =
      new JsonCodec() {
        @Override
        public byte[] encode(Object value) {
          return ("\"" + value + "\"").getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public <T> T decode(byte[] data, Type type) throws LitheJsonException {
          throw new UnsupportedOperationException();
        }
      };

  @Test
  void webApplicationStreamsSseEventsOverJdkServer() throws Exception {
    Router router =
        new RouteTableBuilder()
            .add(new RouteDefinition(HttpMethod.GET, "/sse", "sse"))
            .add(new RouteDefinition(HttpMethod.GET, "/download", "download"))
            .build();
    WebApplication app =
        WebApplication.builder()
            .router(router)
            .jsonCodec(CODEC)
            .handler(
                "sse",
                (req, res) -> {
                  res.status(200);
                  try (StreamingResponse stream = res.stream("text/event-stream")) {
                    stream.text("event: message\ndata: ").json("hello").text("\n\n");
                    stream.text("event: message\ndata: ").json("world").text("\n\n");
                  }
                })
            .handler(
                "download",
                (req, res) -> {
                  res.header("Content-Disposition", "attachment; filename=hello.txt");
                  try (StreamingResponse stream = res.stream("text/plain; charset=UTF-8")) {
                    stream.text("chunk-a-").text("chunk-b");
                  }
                })
            .build();
    HttpServer server =
        new JdkHttpServerProvider()
            .create(
                HttpServerConfig.builder()
                    .host("127.0.0.1")
                    .port(0)
                    .shutdownTimeout(Duration.ofMillis(100))
                    .build(),
                app);
    server.start();
    try {
      String sse = rawGet(server.port(), "/sse");
      String sseHeaders = sse.substring(0, sse.indexOf("\r\n\r\n")).toLowerCase();
      assertTrue(sseHeaders.contains("transfer-encoding: chunked"), sse);
      assertTrue(sseHeaders.contains("content-type: text/event-stream"), sse);
      assertTrue(sse.contains("event: message"), sse);
      assertTrue(sse.contains("\"hello\""), sse);
      assertTrue(sse.contains("\"world\""), sse);

      String download = rawGet(server.port(), "/download");
      assertTrue(
          download.toLowerCase().contains("content-disposition: attachment; filename=hello.txt"),
          download);
      assertTrue(
          download.contains("chunk-a-\r\n7\r\nchunk-b"), download); // chunk boundaries visible
    } finally {
      server.abort();
    }
  }

  private static String rawGet(int port, String path) throws Exception {
    try (Socket socket = new Socket("127.0.0.1", port)) {
      socket.setSoTimeout(4000);
      socket
          .getOutputStream()
          .write(
              ("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                  .getBytes(StandardCharsets.US_ASCII));
      socket.getOutputStream().flush();
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
