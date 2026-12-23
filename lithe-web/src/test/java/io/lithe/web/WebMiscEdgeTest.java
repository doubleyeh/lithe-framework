package io.lithe.web;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import io.lithe.http.Header;
import io.lithe.http.Headers;
import io.lithe.http.HttpPart;
import io.lithe.http.HttpRequest;
import io.lithe.http.HttpResponse;
import io.lithe.http.LitheHttpException;
import io.lithe.router.RouteDefinition;
import io.lithe.router.RouteTableBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WebMiscEdgeTest {

  @Test
  void multipartHandlesLfOnlyUnquotedAttributesAndMalformedParts() {
    List<HttpPart> lf =
        MultipartParser.parse(
            "multipart/form-data; boundary=b",
            ("--b\nContent-Disposition: form-data; name=field\n\nvalue\n--b--\n")
                .getBytes(StandardCharsets.ISO_8859_1));
    assertEquals(1, lf.size());
    assertEquals("field", lf.get(0).name());
    assertEquals("value", lf.get(0).text());

    List<HttpPart> quoted =
        MultipartParser.parse(
            "multipart/form-data; boundary=\"q\"",
            ("--q\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nv\r\n--q--\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
    assertEquals("a", quoted.get(0).name());

    assertTrue(
        MultipartParser.parse(
                "multipart/form-data; boundary=b",
                "--b\r\nbroken".getBytes(StandardCharsets.ISO_8859_1))
            .isEmpty());
    assertTrue(
        MultipartParser.parse(
                "multipart/form-data; boundary=b",
                "--b\r\nContent-Disposition: form-data; name=\"a\""
                    .getBytes(StandardCharsets.ISO_8859_1))
            .isEmpty());
  }

  @Test
  void requestContextAndResponseContextEdgeCases() {
    Map<String, List<String>> headers = new LinkedHashMap<>();
    headers.put("H", List.of("v1", "v2"));
    HttpRequest request =
        new HttpRequest() {
          public HttpMethod method() {
            return HttpMethod.GET;
          }

          public String rawTarget() {
            return "/";
          }

          public String rawPath() {
            return "/p";
          }

          public String rawQuery() {
            return null;
          }

          public Headers headers() {
            return new Headers() {
              public List<String> get(String name) {
                return headers.getOrDefault(name, List.of());
              }

              public String first(String name) {
                List<String> v = get(name);
                return v.isEmpty() ? null : v.get(0);
              }

              public boolean contains(String name) {
                return headers.containsKey(name);
              }

              public List<Header> all() {
                return List.of();
              }
            };
          }

          public long contentLength() {
            return 7;
          }

          public InputStream body() {
            return new InputStream() {
              public int read() throws IOException {
                throw new IOException("read");
              }
            };
          }

          public String remoteAddress() {
            return "1.2.3.4";
          }
        };
    RequestContextImpl ctx =
        new RequestContextImpl(request, EmptyPathParams.INSTANCE, new WebEdgeTest.DummyCodec());
    assertSame(EmptyPathParams.INSTANCE, ctx.pathParams());
    assertEquals(List.of("v1", "v2"), ctx.headers("H"));
    assertEquals(7, ctx.contentLength());
    assertEquals("1.2.3.4", ctx.remoteAddress());
    assertThrows(LitheHttpException.class, ctx::body);

    HttpRequest limitRequest =
        new HttpRequest() {
          public HttpMethod method() {
            return HttpMethod.GET;
          }

          public String rawTarget() {
            return "/";
          }

          public String rawPath() {
            return "/";
          }

          public String rawQuery() {
            return null;
          }

          public Headers headers() {
            return new Headers() {
              public List<String> get(String name) {
                return List.of();
              }

              public String first(String name) {
                return null;
              }

              public boolean contains(String name) {
                return false;
              }

              public List<Header> all() {
                return List.of();
              }
            };
          }

          public long contentLength() {
            return 0;
          }

          public InputStream body() {
            return new InputStream() {
              public int read() {
                throw new LitheHttpException(LitheHttpException.Reason.PAYLOAD_TOO_LARGE, "big");
              }
            };
          }

          public String remoteAddress() {
            return null;
          }
        };
    RequestContextImpl ctx2 =
        new RequestContextImpl(
            limitRequest, EmptyPathParams.INSTANCE, new WebEdgeTest.DummyCodec());
    LitheHttpException ex = assertThrows(LitheHttpException.class, ctx2::body);
    assertEquals(LitheHttpException.Reason.PAYLOAD_TOO_LARGE, ex.reason());

    // ResponseContextImpl addHeader content-type and other
    final Map<String, String> outHeaders = new LinkedHashMap<>();
    final ByteArrayOutputStream body = new ByteArrayOutputStream();
    final boolean[] committed = {false};
    HttpResponse response =
        new HttpResponse() {
          public void setStatus(int code) {}

          public int status() {
            return 200;
          }

          public void setHeader(String name, String value) {
            outHeaders.put(name, value);
          }

          public void addHeader(String name, String value) {
            outHeaders.put(name, value);
          }

          public void write(byte[] data) {
            committed[0] = true;
            body.writeBytes(data);
          }

          public void commit() {
            committed[0] = true;
          }

          public void startStreaming(String contentType) {
            committed[0] = true;
            if (contentType != null) {
              outHeaders.put("Content-Type", contentType);
            }
          }

          public void writeChunk(byte[] data) {
            committed[0] = true;
            body.writeBytes(data);
          }

          public boolean isCommitted() {
            return committed[0];
          }

          public void abort() {
            committed[0] = true;
          }
        };
    ResponseContextImpl rc = new ResponseContextImpl(response, new WebEdgeTest.DummyCodec());
    rc.addHeader("Content-Type", "text/custom");
    rc.text("hi");
    assertEquals("text/custom", outHeaders.get("Content-Type"));
    rc.addHeader("X-A", "1");
    assertThrows(NullPointerException.class, () -> rc.addHeader(null, "v"));
    assertEquals("hi", body.toString(StandardCharsets.UTF_8));
  }

  @Test
  void invalidQueryAndCommittedErrorAbortAndExceptionResolverEdge() {
    WebApplication app =
        WebApplication.builder()
            .router(
                new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/x", "x")).build())
            .jsonCodec(new WebEdgeTest.DummyCodec())
            .handler("x", (req, res) -> res.text("ok"))
            .middleware(
                (req, res, next) -> {
                  res.text("committed");
                  next.run();
                })
            .build();
    WebEdgeTest.FakeRequest req = new WebEdgeTest.FakeRequest();
    req.rawPath = "/x";
    req.rawQuery = "%ZZ";
    WebEdgeTest.FakeResponse res = new WebEdgeTest.FakeResponse();
    app.handle(req, res);
    assertEquals(400, res.status);

    WebEdgeTest.FakeRequest req2 = new WebEdgeTest.FakeRequest();
    req2.rawPath = "/missing";
    WebEdgeTest.FakeResponse res2 = new WebEdgeTest.FakeResponse();
    app.handle(req2, res2);
    assertTrue(res2.aborted);

    // ExceptionResolver selection
    ExceptionHandler h1 = (ex, rq, rs) -> {};
    ExceptionHandler h2 = (ex, rq, rs) -> {};
    ExceptionHandler h3 = (ex, rq, rs) -> {};
    ExceptionResolver resolver =
        new ExceptionResolver(
            List.of(
                ExceptionResolver.registration(IllegalStateException.class, h1, 0),
                ExceptionResolver.registration(RuntimeException.class, h2, 5),
                ExceptionResolver.registration(RuntimeException.class, h3, 1),
                ExceptionResolver.registration(IllegalArgumentException.class, h1, 0)));
    assertSame(h3, resolver.resolve(new RuntimeException("x")));
    assertNull(resolver.resolve(new Exception("x")));
    assertSame(h3, resolver.resolve(new RuntimeException("x") {}));
    @SuppressWarnings({"unchecked", "rawtypes"})
    Class<? extends Throwable> runnable = (Class) Runnable.class;
    ExceptionResolver ifaceResolver =
        new ExceptionResolver(List.of(ExceptionResolver.registration(runnable, h2, 0)));
    assertSame(h2, ifaceResolver.resolve(new InterfaceException()));
  }

  static class InterfaceException extends Exception implements Runnable {
    public void run() {}
  }

  @Test
  void emptyParamsAndQueryParserAndExceptionConstructor() {
    EmptyPathParams p = EmptyPathParams.INSTANCE;
    assertEquals(0, p.size());
    assertThrows(IndexOutOfBoundsException.class, () -> p.nameAt(0));
    assertThrows(IndexOutOfBoundsException.class, () -> p.valueAt(0));
    assertNull(p.get("x"));
    LitheWebException ex =
        new LitheWebException(
            LitheWebException.Reason.INVALID_QUERY, "m", new RuntimeException("c"));
    assertEquals("c".length(), 1);
    assertEquals("c", ex.getCause().getMessage());

    Map<String, List<String>> parsed = QueryParser.parse("a=%4A&b=1&c=hello+world&d=%6a");
    assertEquals("J", parsed.get("a").get(0));
    assertEquals("j", parsed.get("d").get(0));
    assertEquals("hello world", parsed.get("c").get(0));
    assertThrows(LitheWebException.class, () -> QueryParser.parse("a=%"));
    assertThrows(LitheWebException.class, () -> QueryParser.parse("a=%ZZ"));
    assertThrows(LitheWebException.class, () -> QueryParser.parse("a=%FF"));
  }
}
