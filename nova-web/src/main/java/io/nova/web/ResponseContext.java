package io.nova.web;

import io.nova.json.NovaJsonException;
import java.time.Duration;
import java.util.Objects;

/** Per-request response writer, valid only during the current handler execution. */
public interface ResponseContext {

  /** Sets status before commit. */
  void status(int status);

  /** Returns current status; default 200. */
  int status();

  /** Sets (replaces) a response header; IllegalStateException after commit. */
  void header(String name, String value);

  /** Adds a response header value; IllegalStateException after commit. */
  void addHeader(String name, String value);

  /** Appends a Set-Cookie header; IllegalStateException after commit. */
  default void cookie(Cookie cookie) {
    Objects.requireNonNull(cookie, "cookie");
    addHeader("Set-Cookie", cookie.toHeaderValue());
  }

  /** Expires a cookie with the default path. */
  default void clearCookie(String name) {
    clearCookie(name, "/");
  }

  /** Expires a cookie for the given path. */
  default void clearCookie(String name, String path) {
    cookie(Cookie.builder(name, "").path(path).maxAge(Duration.ZERO).build());
  }

  /** Writes UTF-8 text, defaulting Content-Type to text/plain; charset=UTF-8; commits response. */
  void text(String text);

  /** Writes JSON, defaulting Content-Type to application/json; commits response. */
  void json(Object value) throws NovaJsonException;

  /** Sets status then writes JSON. */
  void json(int status, Object value) throws NovaJsonException;

  /** Writes raw bytes; commits response. */
  void bytes(byte[] data);

  boolean isCommitted();

  /** Aborts underlying connection. */
  void abort();
}
