package io.lithe.web;

import io.lithe.json.LitheJsonException;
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
  void json(Object value) throws LitheJsonException;

  /** Sets status then writes JSON. */
  void json(int status, Object value) throws LitheJsonException;

  /** Writes raw bytes; commits response. */
  void bytes(byte[] data);

  /**
   * Starts a chunked streaming response and returns a handle for writing body chunks.
   *
   * <p>The response is committed when streaming starts; set status and headers before calling this
   * method. The optional content type is applied as the default {@code Content-Type} when not
   * already set.
   *
   * @param contentType content type such as {@code text/event-stream}, or {@code null}
   */
  /**
   * Starts a chunked streaming response and returns a handle for writing body chunks.
   *
   * <p>Implementations that do not support streaming fall back to writing the whole body as bytes
   * on {@link StreamingResponse#close()}.
   *
   * @param contentType content type such as {@code text/event-stream}, or {@code null}
   */
  default StreamingResponse stream(String contentType) {
    if (contentType != null) {
      header("Content-Type", contentType);
    }
    final boolean[] closed = {false};
    return new StreamingResponse() {
      @Override
      public StreamingResponse bytes(byte[] data) {
        ResponseContext.this.bytes(data);
        return this;
      }

      @Override
      public StreamingResponse text(String text, java.nio.charset.Charset charset) {
        java.util.Objects.requireNonNull(text, "text");
        java.util.Objects.requireNonNull(charset, "charset");
        return bytes(text.getBytes(charset));
      }

      @Override
      public StreamingResponse json(Object value) throws LitheJsonException {
        // Fallback cannot access the configured codec; use the context's own json writer.
        ResponseContext.this.json(value);
        return this;
      }

      @Override
      public StreamingResponse flush() {
        return this;
      }

      @Override
      public void close() {
        if (!closed[0]) {
          closed[0] = true;
        }
      }
    };
  }

  /** Convenience overload equivalent to {@code stream(null)}. */
  default StreamingResponse stream() {
    return stream(null);
  }

  boolean isCommitted();

  /** Aborts underlying connection. */
  void abort();
}
