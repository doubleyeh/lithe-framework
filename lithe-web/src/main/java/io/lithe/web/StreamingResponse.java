package io.lithe.web;

import io.lithe.json.LitheJsonException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Handle for writing a chunked response body. Obtained from {@link ResponseContext#stream(String)}.
 *
 * <p>Not thread-safe; valid only during the current request. Headers must be set before obtaining
 * the stream because the response is committed when streaming starts.
 */
public interface StreamingResponse extends AutoCloseable {

  /** Writes one raw chunk of bytes. */
  StreamingResponse bytes(byte[] data);

  /** Writes one chunk of UTF-8 text. */
  default StreamingResponse text(String text) {
    return text(text, StandardCharsets.UTF_8);
  }

  /** Writes one chunk of text encoded with the given charset. */
  StreamingResponse text(String text, Charset charset);

  /** Writes one object as a JSON chunk. */
  StreamingResponse json(Object value) throws LitheJsonException;

  /** Flushes all data written so far to the transport. */
  StreamingResponse flush();

  /** Completes the streaming body; idempotent. */
  @Override
  void close();
}
