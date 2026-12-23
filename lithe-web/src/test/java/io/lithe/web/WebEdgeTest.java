package io.lithe.web;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import io.lithe.http.Headers;
import io.lithe.http.HttpRequest;
import io.lithe.http.HttpResponse;
import io.lithe.http.LitheHttpException;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import io.lithe.router.LitheRouterException;
import io.lithe.router.RouteDefinition;
import io.lithe.router.RouteTableBuilder;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WebEdgeTest {

  static final class DummyCodec implements JsonCodec {
    RuntimeException onEncode;
    RuntimeException onDecode;

    @Override
    public byte[] encode(Object value) {
      if (onEncode != null) throw (RuntimeException) onEncode;
      return String.valueOf(value).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public <T> T decode(byte[] data, java.lang.reflect.Type type) {
      if (onDecode != null) throw (RuntimeException) onDecode;
      @SuppressWarnings("unchecked")
      T value = (T) new String(data, StandardCharsets.UTF_8);
      return value;
    }
  }

  static final class FakeRequest implements HttpRequest {
    HttpMethod method = HttpMethod.GET;
    String rawPath = "/";
    String rawQuery;
    long contentLength = -1;
    byte[] body = new byte[0];
    boolean bodyRead;
    final Map<String, String> headerMap = new LinkedHashMap<>();
    String remote = null;

    @Override
    public HttpMethod method() {
      return method;
    }

    @Override
    public String rawTarget() {
      return rawPath + (rawQuery == null ? "" : "?" + rawQuery);
    }

    @Override
    public String rawPath() {
      return rawPath;
    }

    @Override
    public String rawQuery() {
      return rawQuery;
    }

    @Override
    public Headers headers() {
      Map<String, String> map = headerMap;
      return new Headers() {
        public List<String> get(String name) {
          for (var e : map.entrySet())
            if (e.getKey().equalsIgnoreCase(name)) return List.of(e.getValue());
          return List.of();
        }

        public String first(String name) {
          List<String> v = get(name);
          return v.isEmpty() ? null : v.get(0);
        }

        public boolean contains(String name) {
          return !get(name).isEmpty();
        }

        public List<io.lithe.http.Header> all() {
          return List.of();
        }
      };
    }

    @Override
    public long contentLength() {
      return contentLength;
    }

    @Override
    public InputStream body() {
      if (bodyRead) throw new IllegalStateException("read once");
      bodyRead = true;
      return new ByteArrayInputStream(body);
    }

    @Override
    public String remoteAddress() {
      return remote;
    }
  }

  static final class FakeResponse implements HttpResponse {
    int status = 200;
    final Map<String, String> headers = new LinkedHashMap<>();
    final ByteArrayOutputStream body = new ByteArrayOutputStream();
    boolean committed;
    boolean aborted;
    boolean commitCalled;

    @Override
    public void setStatus(int code) {
      status = code;
    }

    @Override
    public int status() {
      return status;
    }

    @Override
    public void setHeader(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void addHeader(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void write(byte[] data) {
      committed = true;
      body.writeBytes(data);
    }

    @Override
    public void commit() {
      committed = true;
      commitCalled = true;
    }

    @Override
    public boolean isCommitted() {
      return committed;
    }

    @Override
    public void abort() {
      aborted = true;
      committed = true;
    }
  }

  private static WebApplication app(
      RouteTableBuilder routes, Map<String, Handler> handlers, Middleware... middlewares) {
    RouteTableBuilder builder = routes;
    WebApplication.Builder web =
        WebApplication.builder()
            .router(builder.build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024);
    for (Map.Entry<String, Handler> e : handlers.entrySet()) {
      web.handler(e.getKey(), e.getValue());
    }
    for (Middleware m : middlewares) {
      web.middleware(m);
    }
    return web.build();
  }

  @Test
  void requestContextReadsAndMultipartDefaults() {
    FakeRequest request = new FakeRequest();
    request.method = HttpMethod.POST;
    request.rawPath = "/a";
    request.rawQuery = "x=1&x=2&y=hello%20world";
    request.headerMap.put("Content-Type", "multipart/form-data; boundary=abc");
    request.body =
        ("--abc\r\nContent-Disposition: form-data; name=\"f\"\r\n\r\nvalue\r\n" + "--abc--\r\n")
            .getBytes(StandardCharsets.ISO_8859_1);
    DummyCodec codec = new DummyCodec();
    RequestContextImpl context = new RequestContextImpl(request, EmptyPathParams.INSTANCE, codec);
    assertEquals(HttpMethod.POST, context.method());
    assertEquals("/a", context.path());
    assertEquals("1", context.queryParam("x"));
    assertEquals(List.of("1", "2"), context.queryParams("x"));
    assertTrue(context.queryParams("missing").isEmpty());
    assertNull(context.queryParam("missing"));
    assertEquals("hello world", context.queryParam("y"));
    assertEquals("value", context.part("f").text());
    assertNull(context.part("missing"));
    assertEquals(1, context.parts().size());
    assertThrows(IllegalStateException.class, context::body);
  }

  @Test
  void requestContextBodyAndJsonErrors() {
    FakeRequest request = new FakeRequest();
    DummyCodec codec = new DummyCodec();
    RequestContextImpl context = new RequestContextImpl(request, EmptyPathParams.INSTANCE, codec);
    assertArrayEquals(new byte[0], context.body());
    assertThrows(IllegalStateException.class, context::body);
    // default interface methods
    RequestContext minimal =
        new RequestContext() {
          public HttpMethod method() {
            return HttpMethod.GET;
          }

          public String path() {
            return "/";
          }

          public io.lithe.router.PathParams pathParams() {
            return EmptyPathParams.INSTANCE;
          }

          public String pathParam(String name) {
            return null;
          }

          public String queryParam(String name) {
            return null;
          }

          public List<String> queryParams(String name) {
            return List.of();
          }

          public String header(String name) {
            return null;
          }

          public List<String> headers(String name) {
            return List.of();
          }

          public long contentLength() {
            return -1;
          }

          public byte[] body() {
            return new byte[0];
          }

          public <T> T jsonBody(java.lang.reflect.Type type) {
            return null;
          }

          public String remoteAddress() {
            return null;
          }
        };
    assertTrue(minimal.parts().isEmpty());
    assertNull(minimal.part("x"));
  }

  @Test
  void pipelineErrorsAndMiddlewareRules() {
    RouteTableBuilder routes =
        new RouteTableBuilder()
            .add(new RouteDefinition(HttpMethod.GET, "/ok", "ok"))
            .add(new RouteDefinition(HttpMethod.POST, "/only", "only"))
            .add(new RouteDefinition(HttpMethod.GET, "/missing-handler", "missing"))
            .add(new RouteDefinition(HttpMethod.GET, "/boom", "boom"));
    Map<String, Handler> handlers = new LinkedHashMap<>();
    handlers.put("ok", (req, res) -> res.text("ok"));
    handlers.put("only", (req, res) -> res.text("only"));
    handlers.put(
        "boom",
        (req, res) -> {
          throw new RuntimeException("boom");
        });
    WebApplication web = app(routes, handlers);

    FakeRequest req = new FakeRequest();
    req.rawPath = "/nope";
    FakeResponse res = new FakeResponse();
    web.handle(req, res);
    assertEquals(404, res.status);

    FakeRequest tooBig = new FakeRequest();
    tooBig.contentLength = 2048;
    FakeResponse tooBigRes = new FakeResponse();
    web.handle(tooBig, tooBigRes);
    assertEquals(413, tooBigRes.status);

    FakeRequest method = new FakeRequest();
    method.method = HttpMethod.PUT;
    method.rawPath = "/ok";
    FakeResponse methodRes = new FakeResponse();
    web.handle(method, methodRes);
    assertEquals(405, methodRes.status);
    assertTrue(methodRes.headers.get("Allow").contains("GET"));

    FakeRequest options = new FakeRequest();
    options.method = HttpMethod.OPTIONS;
    options.rawPath = "/ok";
    FakeResponse optionsRes = new FakeResponse();
    web.handle(options, optionsRes);
    assertEquals(204, optionsRes.status);
    assertTrue(optionsRes.commitCalled);

    FakeRequest missingHandler = new FakeRequest();
    missingHandler.rawPath = "/missing-handler";
    FakeResponse missingRes = new FakeResponse();
    web.handle(missingHandler, missingRes);
    assertEquals(500, missingRes.status);

    FakeRequest boom = new FakeRequest();
    boom.rawPath = "/boom";
    FakeResponse boomRes = new FakeResponse();
    web.handle(boom, boomRes);
    assertEquals(500, boomRes.status);
  }

  @Test
  void exceptionMappingsAndCustomHandlers() {
    RouteTableBuilder routes =
        new RouteTableBuilder()
            .add(new RouteDefinition(HttpMethod.GET, "/json", "json"))
            .add(new RouteDefinition(HttpMethod.GET, "/http", "http"))
            .add(new RouteDefinition(HttpMethod.GET, "/web", "web"))
            .add(new RouteDefinition(HttpMethod.GET, "/router", "router"))
            .add(new RouteDefinition(HttpMethod.GET, "/custom", "custom"))
            .add(new RouteDefinition(HttpMethod.GET, "/customfail", "customfail"));

    // payload exceeds max -> 413 before dispatch
    WebApplication tooBig =
        app(
            new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/", "r")),
            Map.of("r", (req, res) -> {}));
    FakeRequest big = new FakeRequest();
    big.contentLength = 5000;
    FakeResponse bigRes = new FakeResponse();
    tooBig.handle(big, bigRes);
    assertEquals(413, bigRes.status);

    // exception mappings via handlers
    record Case(
        HttpMethod method, String path, RuntimeException ex, Class<? extends Throwable> type) {}
    assertMapping(
        routes,
        "/json",
        () -> new LitheJsonException(LitheJsonException.Reason.ENCODE_FAILED, "x"),
        500);
    assertMapping(
        routes,
        "/json",
        () -> new LitheJsonException(LitheJsonException.Reason.INPUT_TOO_LARGE, "x"),
        413);
    assertMapping(
        routes,
        "/json",
        () -> new LitheJsonException(LitheJsonException.Reason.MALFORMED_JSON, "x"),
        400);
    assertMapping(
        routes,
        "/json",
        () -> new LitheJsonException(LitheJsonException.Reason.TYPE_MISMATCH, "x"),
        400);
    assertMapping(
        routes,
        "/json",
        () -> new LitheJsonException(LitheJsonException.Reason.UNSUPPORTED_TYPE, "x"),
        400);
    assertMapping(
        routes,
        "/http",
        () -> new LitheHttpException(LitheHttpException.Reason.BODY_READ_FAILED, "x"),
        400);
    assertMapping(
        routes,
        "/http",
        () -> new LitheHttpException(LitheHttpException.Reason.PAYLOAD_TOO_LARGE, "x"),
        413);
    assertMapping(
        routes,
        "/http",
        () -> new LitheHttpException(LitheHttpException.Reason.CONNECTION_ABORTED, "x"),
        500);
    assertMapping(
        routes,
        "/web",
        () -> new LitheWebException(LitheWebException.Reason.INVALID_QUERY, "x"),
        400);
    assertMapping(
        routes,
        "/web",
        () -> new LitheWebException(LitheWebException.Reason.INVALID_BODY, "x"),
        400);
    assertMapping(
        routes,
        "/web",
        () -> new LitheWebException(LitheWebException.Reason.NEXT_ALREADY_CALLED, "x"),
        500);
    assertMapping(
        routes,
        "/router",
        () -> new LitheRouterException(LitheRouterException.Reason.INVALID_PATH, "x"),
        400);
    assertMapping(
        routes,
        "/router",
        () -> new LitheRouterException(LitheRouterException.Reason.DUPLICATE_ROUTE_ID, "x"),
        500);
  }

  private static void assertMapping(
      RouteTableBuilder template,
      String path,
      java.util.function.Supplier<RuntimeException> ex,
      int status) {
    // build a fresh app with the specific exception thrown from path's handler
    RouteDefinition def = new RouteDefinition(HttpMethod.GET, path, "h");
    RouteTableBuilder rb = new RouteTableBuilder().add(def);
    FakeResponse res = new FakeResponse();
    Handler handler =
        (req, r) -> {
          throw ex.get();
        };
    WebApplication web =
        WebApplication.builder()
            .router(rb.build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024)
            .handler("h", handler)
            .build();
    FakeRequest req = new FakeRequest();
    req.rawPath = path;
    web.handle(req, res);
    assertEquals(status, res.status);
  }

  @Test
  void customExceptionHandlerAndMiddlewareNextRules() {
    RouteTableBuilder routes =
        new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/e", "e"));
    FakeResponse committedRes = new FakeResponse();
    WebApplication web =
        WebApplication.builder()
            .router(routes.build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024)
            .handler(
                "e",
                (req, res) -> {
                  throw new IllegalArgumentException("bad");
                })
            .exceptionHandler(
                IllegalArgumentException.class,
                (ex, req, res) -> {
                  res.status(422);
                  res.text("handled");
                })
            .build();
    FakeRequest req = new FakeRequest();
    req.rawPath = "/e";
    web.handle(req, committedRes);
    assertEquals(422, committedRes.status);
    assertEquals("handled", committedRes.body.toString(StandardCharsets.UTF_8));

    // handler writes then throws -> abort (no exception handler)
    FakeResponse aborted = new FakeResponse();
    WebApplication web2 =
        WebApplication.builder()
            .router(
                new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/x", "x")).build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024)
            .handler(
                "x",
                (req2, res2) -> {
                  res2.text("partial");
                  throw new RuntimeException("late");
                })
            .build();
    FakeRequest req2 = new FakeRequest();
    req2.rawPath = "/x";
    web2.handle(req2, aborted);
    assertTrue(aborted.aborted);

    // custom handler that itself throws after writing -> abort
    FakeResponse aborted2 = new FakeResponse();
    WebApplication web3 =
        WebApplication.builder()
            .router(
                new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/x", "x")).build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024)
            .handler(
                "x",
                (req3, res3) -> {
                  throw new IllegalStateException("bad");
                })
            .exceptionHandler(
                IllegalStateException.class,
                (ex, req3, res3) -> {
                  res3.text("partial");
                  throw new RuntimeException("handler fail");
                })
            .build();
    web3.handle(req2, aborted2);
    assertTrue(aborted2.aborted);

    // custom handler throws before commit -> 500
    FakeResponse err500 = new FakeResponse();
    WebApplication web4 =
        WebApplication.builder()
            .router(
                new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/x", "x")).build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024)
            .handler(
                "x",
                (req3, res3) -> {
                  throw new IllegalStateException("bad");
                })
            .exceptionHandler(
                IllegalStateException.class,
                (ex, req3, res3) -> {
                  throw new RuntimeException("handler fail");
                })
            .build();
    web4.handle(req2, err500);
    assertEquals(500, err500.status);

    // middleware next called twice -> 500
    FakeResponse twiceRes = new FakeResponse();
    WebApplication web5 =
        WebApplication.builder()
            .router(
                new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/x", "x")).build())
            .jsonCodec(new DummyCodec())
            .maxRequestBodySize(1024)
            .handler("x", (req3, res3) -> res3.text("ok"))
            .middleware(
                (req3, res3, next) -> {
                  next.run();
                  next.run();
                })
            .build();
    web5.handle(req2, twiceRes);
    assertTrue(twiceRes.aborted);

    // JSON encode failure while writing error -> abort
    DummyCodec failingCodec = new DummyCodec();
    failingCodec.onEncode = new LitheJsonException(LitheJsonException.Reason.ENCODE_FAILED, "fail");
    FakeResponse encodeRes = new FakeResponse();
    WebApplication web6 =
        WebApplication.builder()
            .router(new RouteTableBuilder().build())
            .jsonCodec(failingCodec)
            .maxRequestBodySize(1024)
            .build();
    FakeRequest missing = new FakeRequest();
    missing.rawPath = "/missing";
    web6.handle(missing, encodeRes);
    assertTrue(encodeRes.aborted);
  }

  @Test
  void builderValidationAndMultipartEdgeCases() {
    assertThrows(
        IllegalArgumentException.class, () -> WebApplication.builder().handler("", (a, b) -> {}));
    assertThrows(
        NullPointerException.class, () -> WebApplication.builder().handler(null, (a, b) -> {}));
    assertThrows(NullPointerException.class, () -> WebApplication.builder().handler("a", null));
    WebApplication.Builder dup = WebApplication.builder().handler("a", (req, res) -> {});
    assertThrows(IllegalArgumentException.class, () -> dup.handler("a", (req, res) -> {}));
    assertThrows(NullPointerException.class, () -> WebApplication.builder().build());
    assertThrows(
        NullPointerException.class,
        () -> WebApplication.builder().router(new RouteTableBuilder().build()).build());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            WebApplication.builder()
                .router(new RouteTableBuilder().build())
                .jsonCodec(new DummyCodec())
                .maxRequestBodySize(0)
                .build());

    assertThrows(
        LitheWebException.class, () -> MultipartParser.parse("multipart/form-data", new byte[0]));
    assertThrows(
        LitheWebException.class,
        () ->
            MultipartParser.parse(
                "multipart/form-data; boundary=b",
                ("--b\r\nContent-Disposition: form-data; filename=\"x\"\r\n\r\nv\r\n--b--\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1)));
  }
}
