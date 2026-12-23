package io.lithe.http.jdk;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import io.lithe.common.HttpMethod;
import io.lithe.http.HttpHandler;
import io.lithe.http.HttpServer;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.HttpServerState;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class JdkHttpEdgeTest {

  static final class FakeExchange extends HttpExchange {
    final Headers requestHeaders = new Headers();
    final Headers responseHeaders = new Headers();
    final ByteArrayOutputStream body = new ByteArrayOutputStream();
    final AtomicInteger status = new AtomicInteger(-1);
    final AtomicInteger contentLength = new AtomicInteger(-2);
    final AtomicInteger closes = new AtomicInteger();
    boolean throwOnSend;
    byte[] requestBody = new byte[0];
    String method = "GET";
    URI uri = URI.create("http://localhost/x");

    HttpExchange proxy() {
      return this;
    }

    @Override
    public Headers getRequestHeaders() {
      return requestHeaders;
    }

    @Override
    public Headers getResponseHeaders() {
      return responseHeaders;
    }

    @Override
    public URI getRequestURI() {
      return uri;
    }

    @Override
    public String getRequestMethod() {
      return method;
    }

    @Override
    public com.sun.net.httpserver.HttpContext getHttpContext() {
      return null;
    }

    @Override
    public void close() {
      closes.incrementAndGet();
    }

    @Override
    public InputStream getRequestBody() {
      return new ByteArrayInputStream(requestBody);
    }

    @Override
    public OutputStream getResponseBody() {
      if (throwOnSend) throw new RuntimeException(new IOException("closed"));
      return body;
    }

    @Override
    public void sendResponseHeaders(int rCode, long responseLength) throws IOException {
      if (throwOnSend) throw new IOException("closed");
      status.set(rCode);
      contentLength.set((int) responseLength);
    }

    @Override
    public InetSocketAddress getRemoteAddress() {
      return new InetSocketAddress("127.0.0.1", 1234);
    }

    @Override
    public int getResponseCode() {
      return status.get();
    }

    @Override
    public com.sun.net.httpserver.HttpPrincipal getPrincipal() {
      return null;
    }

    @Override
    public void setStreams(InputStream i, OutputStream o) {}

    @Override
    public void setAttribute(String name, Object value) {}

    @Override
    public Object getAttribute(String name) {
      return null;
    }

    @Override
    public String getProtocol() {
      return "HTTP/1.1";
    }

    @Override
    public InetSocketAddress getLocalAddress() {
      return new InetSocketAddress("127.0.0.1", 80);
    }
  }

  @Test
  void responseHeaderStatusAndFinishBranches() {
    FakeExchange exchange = new FakeExchange();
    JdkHttpResponse response = new JdkHttpResponse(exchange.proxy(), HttpMethod.GET);
    assertEquals(200, response.status());
    response.setStatus(201);
    assertEquals(201, response.status());
    assertThrows(IllegalArgumentException.class, () -> response.setStatus(999));
    assertThrows(IllegalArgumentException.class, () -> response.setStatus(99));
    response.setHeader("X-Test", "a");
    response.setHeader("x-test", "b");
    response.addHeader("X-Test", "c");
    assertThrows(IllegalArgumentException.class, () -> response.setHeader("", "v"));
    assertThrows(IllegalArgumentException.class, () -> response.setHeader("Bad Name", "v"));
    assertThrows(IllegalArgumentException.class, () -> response.setHeader("X", "bad\nvalue"));
    assertThrows(NullPointerException.class, () -> response.setHeader(null, "v"));
    assertThrows(NullPointerException.class, () -> response.setHeader("X", null));
    response.write("hi".getBytes(StandardCharsets.UTF_8));
    assertTrue(response.isCommitted());
    assertThrows(IllegalStateException.class, () -> response.setStatus(200));
    assertThrows(IllegalStateException.class, () -> response.setHeader("A", "b"));
    assertThrows(IllegalStateException.class, () -> response.commit());
    response.finish();
    assertEquals(201, exchange.status.get());
    assertEquals(2, exchange.contentLength.get());
    assertEquals(List.of("b", "c"), exchange.responseHeaders.get("X-Test"));
    assertEquals("hi", exchange.body.toString(StandardCharsets.UTF_8));

    FakeExchange empty = new FakeExchange();
    JdkHttpResponse r2 = new JdkHttpResponse(empty.proxy(), HttpMethod.GET);
    r2.commit();
    r2.finish();
    assertEquals(-1, empty.contentLength.get());

    FakeExchange head = new FakeExchange();
    JdkHttpResponse r3 = new JdkHttpResponse(head.proxy(), HttpMethod.HEAD);
    r3.write("x".getBytes());
    r3.finish();
    assertEquals(-1, head.contentLength.get());

    FakeExchange failSend = new FakeExchange();
    failSend.throwOnSend = true;
    JdkHttpResponse r4 = new JdkHttpResponse(failSend.proxy(), HttpMethod.GET);
    r4.write("x".getBytes());
    r4.finish();
    assertTrue(failSend.closes.get() >= 1);

    FakeExchange aborted = new FakeExchange();
    JdkHttpResponse r5 = new JdkHttpResponse(aborted.proxy(), HttpMethod.GET);
    r5.abort();
    r5.abort();
    assertTrue(r5.isCommitted());
    assertThrows(IllegalStateException.class, () -> r5.write(new byte[] {1}));
    assertThrows(IllegalStateException.class, r5::commit);
    assertThrows(NullPointerException.class, () -> r5.write(null));
    r5.finish();
    assertEquals(-1, aborted.status.get());
  }

  @Test
  void requestWrapsExchangeAndSingleBodyRead() throws Exception {
    FakeExchange exchange = new FakeExchange();
    exchange.requestHeaders.add("X-A", "1");
    exchange.requestHeaders.add("Content-Length", "4");
    exchange.uri = URI.create("http://localhost/path?q=1");
    exchange.requestBody = "body".getBytes();
    JdkHttpRequest request = new JdkHttpRequest(exchange.proxy(), HttpMethod.POST, 100);
    assertEquals(HttpMethod.POST, request.method());
    assertEquals("/path", request.rawPath());
    assertEquals("q=1", request.rawQuery());
    assertEquals("1", request.headers().first("x-a"));
    assertEquals(4, request.contentLength());
    assertEquals("127.0.0.1", request.remoteAddress());
    InputStream body = request.body();
    assertEquals('b', body.read());
    assertEquals("ody", new String(body.readAllBytes()));
    body.close();
    assertThrows(IllegalStateException.class, request::body);

    FakeExchange noLen = new FakeExchange();
    noLen.requestHeaders.add("Content-Length", "bad");
    assertEquals(-1, new JdkHttpRequest(noLen.proxy(), HttpMethod.GET, 10).contentLength());
    FakeExchange negLen = new FakeExchange();
    negLen.requestHeaders.add("Content-Length", "-5");
    assertEquals(-1, new JdkHttpRequest(negLen.proxy(), HttpMethod.GET, 10).contentLength());
  }

  @Test
  void serverLifecycleErrorsAndUnknownMethod() throws Exception {
    HttpServerConfig config =
        HttpServerConfig.builder()
            .host("127.0.0.1")
            .port(0)
            .shutdownTimeout(Duration.ofMillis(100))
            .build();
    HttpHandler handler = (req, res) -> res.write("ok".getBytes());
    HttpServer server = new JdkHttpServerProvider().create(config, handler);
    assertThrows(IllegalStateException.class, server::port);
    assertTrue(server.awaitDrained(Duration.ZERO));
    assertThrows(IllegalArgumentException.class, () -> server.awaitDrained(Duration.ofSeconds(-1)));
    server.close();
    assertEquals(HttpServerState.STOPPED, server.state());
    server.abort();
    assertEquals(HttpServerState.STOPPED, server.state());

    HttpServer s2 = new JdkHttpServerProvider().create(config, handler);
    s2.start();
    assertThrows(IllegalStateException.class, s2::start);
    // unknown method via raw socket
    try (Socket socket = new Socket("127.0.0.1", s2.port())) {
      socket
          .getOutputStream()
          .write(
              "FOO / HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                  .getBytes(StandardCharsets.US_ASCII));
      String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(response.contains("405"), response);
      assertTrue(response.contains("METHOD_NOT_ALLOWED"), response);
    }
    s2.abort();
    assertEquals(HttpServerState.STOPPED, s2.state());
  }
}
