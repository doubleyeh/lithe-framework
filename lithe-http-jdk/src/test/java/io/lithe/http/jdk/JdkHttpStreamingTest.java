package io.lithe.http.jdk;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.http.HttpServer;
import io.lithe.http.HttpServerConfig;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class JdkHttpStreamingTest {

  private static HttpServerConfig cfg() {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .shutdownTimeout(Duration.ofMillis(100))
        .build();
  }

  @Test
  void chunkedStreamingWritesSseEventsIncrementally() throws Exception {
    CountDownLatch firstChunkSent = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    HttpServer server =
        new JdkHttpServerProvider()
            .create(
                cfg(),
                (req, res) -> {
                  res.setStatus(200);
                  res.startStreaming("text/event-stream");
                  res.writeChunk("data: one\n\n".getBytes(StandardCharsets.UTF_8));
                  firstChunkSent.countDown();
                  try {
                    release.await(5, TimeUnit.SECONDS);
                  } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                  }
                  res.writeChunk("data: two\n\n".getBytes(StandardCharsets.UTF_8));
                  res.finishStreaming();
                });
    server.start();
    try (Socket socket = new Socket("127.0.0.1", server.port())) {
      socket.setSoTimeout(4000);
      socket
          .getOutputStream()
          .write(
              "GET /events HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                  .getBytes(StandardCharsets.US_ASCII));
      socket.getOutputStream().flush();
      BufferedReader reader =
          new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
      String statusLine = reader.readLine();
      assertNotNull(statusLine);
      assertTrue(statusLine.contains("200"), statusLine);
      boolean chunked = false;
      String line;
      while ((line = reader.readLine()) != null && !line.isEmpty()) {
        if (line.equalsIgnoreCase("Transfer-Encoding: chunked")) {
          chunked = true;
        }
      }
      assertTrue(chunked, "expected chunked transfer encoding");
      assertTrue(firstChunkSent.await(3, TimeUnit.SECONDS));
      assertEquals("b", reader.readLine()); // length of "data: one\n\n" in hex
      assertEquals("data: one", reader.readLine());
      assertEquals("", reader.readLine());
      release.countDown();
      List<String> remaining = new ArrayList<>();
      while ((line = reader.readLine()) != null) {
        remaining.add(line);
      }
      String tail = String.join("\n", remaining);
      assertTrue(tail.contains("data: two"), tail);
      assertTrue(tail.contains("0"), tail);
    } finally {
      release.countDown();
      server.abort();
    }
  }

  @Test
  void streamingThroughHttpClientAndIdempotentFinish() throws Exception {
    HttpServer server =
        new JdkHttpServerProvider()
            .create(
                cfg(),
                (req, res) -> {
                  res.setHeader("Content-Disposition", "attachment; filename=data.bin");
                  res.startStreaming("application/octet-stream");
                  res.writeChunk("abc".getBytes(StandardCharsets.UTF_8));
                  res.writeChunk("def".getBytes(StandardCharsets.UTF_8));
                  res.finishStreaming();
                  res.finishStreaming();
                });
    server.start();
    try {
      HttpClient client = HttpClient.newHttpClient();
      var response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/download"))
                  .GET()
                  .build(),
              java.net.http.HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      assertEquals("abcdef", response.body());
      assertEquals(
          "application/octet-stream", response.headers().firstValue("Content-Type").orElse(null));
      assertEquals(
          "attachment; filename=data.bin",
          response.headers().firstValue("Content-Disposition").orElse(null));
      assertEquals("chunked", response.headers().firstValue("Transfer-Encoding").orElse(null));
    } finally {
      server.abort();
    }
  }

  @Test
  void streamingFailureAbortsAndDrainsExchange() throws Exception {
    CountDownLatch failed = new CountDownLatch(1);
    HttpServer server =
        new JdkHttpServerProvider()
            .create(
                cfg(),
                (req, res) -> {
                  res.startStreaming("text/plain");
                  res.writeChunk("partial".getBytes(StandardCharsets.UTF_8));
                  failed.countDown();
                  throw new IllegalStateException("boom");
                });
    server.start();
    try {
      try (Socket socket = new Socket("127.0.0.1", server.port())) {
        socket.setSoTimeout(4000);
        socket
            .getOutputStream()
            .write(
                "GET /fail HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
        assertTrue(failed.await(3, TimeUnit.SECONDS));
        // Client sees headers and the partial chunk, then the connection is cut by abort().
        BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        assertNotNull(reader.readLine());
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
          // consume headers
        }
        assertEquals("7", reader.readLine());
        assertEquals("partial", reader.readLine());
      }
      assertTrue(server.awaitDrained(Duration.ofSeconds(3)));
    } finally {
      server.abort();
    }
  }

  @Test
  void clientDisconnectDuringStreamTriggersCleanup() throws Exception {
    CountDownLatch chunkWritten = new CountDownLatch(1);
    AtomicReference<Throwable> writeFailure = new AtomicReference<>();
    HttpServer server =
        new JdkHttpServerProvider()
            .create(
                cfg(),
                (req, res) -> {
                  res.startStreaming("text/plain");
                  res.writeChunk("hello".getBytes(StandardCharsets.UTF_8));
                  chunkWritten.countDown();
                  try {
                    Thread.sleep(300);
                    res.writeChunk("world".getBytes(StandardCharsets.UTF_8));
                    res.finishStreaming();
                  } catch (Throwable ex) {
                    writeFailure.set(ex);
                    res.abort();
                  }
                });
    server.start();
    try (Socket socket = new Socket("127.0.0.1", server.port())) {
      socket.setSoTimeout(4000);
      socket
          .getOutputStream()
          .write(
              "GET /disconnect HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                  .getBytes(StandardCharsets.US_ASCII));
      socket.getOutputStream().flush();
      assertTrue(chunkWritten.await(3, TimeUnit.SECONDS));
      socket.close(); // abrupt client disconnect
    }
    assertTrue(server.awaitDrained(Duration.ofSeconds(3)));
    assertNotNull(writeFailure.get(), "expected write failure after client disconnect");
  }
}
