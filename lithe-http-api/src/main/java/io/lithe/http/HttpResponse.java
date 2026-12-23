package io.lithe.http;

/** Transport-neutral HTTP response model, valid only for the current request. */
public interface HttpResponse {

  /** Sets status code. Throws IllegalStateException after commit. */
  void setStatus(int statusCode);

  /** Returns current status code; default 200. */
  int status();

  /** Replaces a response header. Throws IllegalStateException after commit. */
  void setHeader(String name, String value);

  /** Appends a response header value. Throws IllegalStateException after commit. */
  void addHeader(String name, String value);

  /** Writes bytes, committing headers on first write. */
  void write(byte[] data);

  /** Commits headers with no body. Throws IllegalStateException if already committed. */
  void commit();

  boolean isCommitted();

  /** Aborts the underlying connection; idempotent. */
  void abort();

  /**
   * Commits the response headers and starts a streaming (chunked) body.
   *
   * <p>After this call the status and headers can no longer be changed; subsequent body data must
   * be written with {@link #writeChunk(byte[])} and completed with {@link #finishStreaming()}. The
   * optional {@code contentType} is used as the default {@code Content-Type} when that header has
   * not been set yet.
   *
   * @param contentType content type for the streamed body, or {@code null} to use existing headers
   * @throws IllegalStateException if the response is already committed or aborted
   */
  default void startStreaming(String contentType) {
    throw new UnsupportedOperationException("streaming is not supported by this HTTP adapter");
  }

  /**
   * Writes one chunk of body data. Implicitly starts streaming with no content type if only {@link
   * #write(byte[])} was used so far.
   *
   * @param data chunk bytes; must not be {@code null}
   * @throws IllegalStateException if the response has been aborted or streaming was already
   *     finished
   */
  default void writeChunk(byte[] data) {
    throw new UnsupportedOperationException("streaming is not supported by this HTTP adapter");
  }

  /**
   * Completes the streaming body. Idempotent; may also be used to finish a response started via
   * {@link #write(byte[])}.
   */
  default void finishStreaming() {
    // Default no-op for adapters that buffer the whole body.
  }
}
