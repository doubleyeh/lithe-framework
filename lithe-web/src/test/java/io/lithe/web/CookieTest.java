package io.lithe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.common.HttpMethod;
import io.lithe.http.Header;
import io.lithe.http.Headers;
import io.lithe.http.HttpRequest;
import io.lithe.http.HttpResponse;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CookieTest {

  @Test
  void buildsSetCookieHeaderWithAttributes() {
    Cookie cookie =
        Cookie.builder("sid", "abc")
            .domain("example.com")
            .maxAge(Duration.ofMinutes(5))
            .secure(true)
            .httpOnly(false)
            .sameSite(Cookie.SameSite.NONE)
            .build();
    assertEquals(
        "sid=abc; Path=/; Domain=example.com; Max-Age=300; Secure; SameSite=None",
        cookie.toHeaderValue());
    assertEquals(
        "a=b; Path=/c; Max-Age=0; HttpOnly; SameSite=Lax",
        Cookie.builder("a", "b").path("/c").maxAge(Duration.ZERO).build().toHeaderValue());
    assertEquals(
        "x=y; HttpOnly; SameSite=Strict",
        Cookie.builder("x", "y")
            .path(null)
            .sameSite(Cookie.SameSite.STRICT)
            .build()
            .toHeaderValue());
  }

  @Test
  void validatesCookieInput() {
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("", "v"));
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("a b", "v"));
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("a", "x;y"));
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("a", "x\r\n"));
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("a", "x\"y"));
    assertThrows(NullPointerException.class, () -> Cookie.builder("a", null));
    assertThrows(NullPointerException.class, () -> Cookie.builder(null, "v"));
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("a", "b").path("p;q"));
    assertThrows(IllegalArgumentException.class, () -> Cookie.builder("a", "b").domain(""));
    assertThrows(
        IllegalArgumentException.class,
        () -> Cookie.builder("a", "b").maxAge(Duration.ofSeconds(-1)));
    assertThrows(
        IllegalArgumentException.class,
        () -> Cookie.builder("a", "b").sameSite(Cookie.SameSite.NONE).build());
    assertFalse(Cookie.builder("a", "b").build().secure());
    assertTrue(Cookie.builder("a", "b").build().httpOnly());
  }

  @Test
  void parsesRequestCookies() {
    RequestContext context =
        new RequestContextImpl(
            request(List.of("first=1; second=\"two\"", "third=3; first=override"), Map.of()),
            EMPTY_PATH_PARAMS,
            NOOP_CODEC);
    assertEquals("1", context.cookie("first"));
    assertEquals("two", context.cookie("second"));
    assertEquals("3", context.cookie("third"));
    assertNull(context.cookie("missing"));
    assertEquals(List.of("first", "second", "third"), new ArrayList<>(context.cookies().keySet()));
    assertThrows(UnsupportedOperationException.class, () -> context.cookies().put("x", "y"));
    assertThrows(NullPointerException.class, () -> context.cookie(null));
  }

  @Test
  void parsesMalformedCookieHeaderLeniently() {
    RequestContext context =
        new RequestContextImpl(
            request(List.of("noequals;; =empty; ok=yes=more"), Map.of()),
            EMPTY_PATH_PARAMS,
            NOOP_CODEC);
    assertEquals("yes=more", context.cookie("ok"));
    assertNull(context.cookie("noequals"));
    assertTrue(context.cookies().containsKey("ok"));
  }

  @Test
  void writesAndClearsResponseCookies() {
    RecordingResponse raw = new RecordingResponse();
    ResponseContext context = new ResponseContextImpl(raw, NOOP_CODEC);
    context.header("X-Test", "no-store");
    context.cookie(Cookie.builder("sid", "abc").maxAge(Duration.ofHours(1)).build());
    context.cookie(Cookie.builder("pref", "dark").httpOnly(false).build());
    context.clearCookie("sid");
    context.clearCookie("legacy", "/old");
    assertEquals(
        List.of(
            "sid=abc; Path=/; Max-Age=3600; HttpOnly; SameSite=Lax",
            "pref=dark; Path=/; SameSite=Lax",
            "sid=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax",
            "legacy=; Path=/old; Max-Age=0; HttpOnly; SameSite=Lax"),
        raw.setCookies);
    assertEquals("no-store", raw.headers.get("X-Test"));
    assertThrows(NullPointerException.class, () -> context.cookie(null));
  }

  private static final JsonCodec NOOP_CODEC =
      new JsonCodec() {
        @Override
        public byte[] encode(Object value) {
          return new byte[0];
        }

        @Override
        public <T> T decode(byte[] data, Type type) throws LitheJsonException {
          throw new UnsupportedOperationException();
        }
      };

  private static final io.lithe.router.PathParams EMPTY_PATH_PARAMS =
      new io.lithe.router.PathParams() {
        @Override
        public int size() {
          return 0;
        }

        @Override
        public String nameAt(int index) {
          throw new IndexOutOfBoundsException();
        }

        @Override
        public String valueAt(int index) {
          throw new IndexOutOfBoundsException();
        }

        @Override
        public String get(String name) {
          return null;
        }
      };

  private static HttpRequest request(List<String> cookieHeaders, Map<String, String> headers) {
    List<Header> all = new ArrayList<>();
    for (String value : cookieHeaders) {
      all.add(new Header("Cookie", List.of(value)));
    }
    headers.forEach((name, value) -> all.add(new Header(name, List.of(value))));
    Headers instance =
        new Headers() {
          @Override
          public List<String> get(String name) {
            return all.stream()
                .filter(header -> header.name().equalsIgnoreCase(name))
                .flatMap(header -> header.values().stream())
                .toList();
          }

          @Override
          public String first(String name) {
            List<String> values = get(name);
            return values.isEmpty() ? null : values.get(0);
          }

          @Override
          public boolean contains(String name) {
            return !get(name).isEmpty();
          }

          @Override
          public List<Header> all() {
            return List.copyOf(all);
          }
        };
    return new HttpRequest() {
      @Override
      public HttpMethod method() {
        return HttpMethod.GET;
      }

      @Override
      public String rawTarget() {
        return "/";
      }

      @Override
      public String rawPath() {
        return "/";
      }

      @Override
      public String rawQuery() {
        return null;
      }

      @Override
      public Headers headers() {
        return instance;
      }

      @Override
      public long contentLength() {
        return -1;
      }

      @Override
      public InputStream body() {
        return new ByteArrayInputStream(new byte[0]);
      }

      @Override
      public String remoteAddress() {
        return null;
      }
    };
  }

  private static final class RecordingResponse implements HttpResponse {
    private int status = 200;
    private final Map<String, String> headers = new java.util.LinkedHashMap<>();
    private final List<String> setCookies = new ArrayList<>();
    private boolean committed;

    @Override
    public void setStatus(int statusCode) {
      status = statusCode;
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
      if (name.equalsIgnoreCase("Set-Cookie")) {
        setCookies.add(value);
      } else {
        headers.put(name, value);
      }
    }

    @Override
    public void write(byte[] data) {
      committed = true;
    }

    @Override
    public void commit() {
      committed = true;
    }

    @Override
    public boolean isCommitted() {
      return committed;
    }

    @Override
    public void abort() {}
  }
}
