package io.lithe.http;

import io.lithe.common.HttpMethod;
import java.io.InputStream;

/** Transport-neutral, single-request HTTP request model. */
public interface HttpRequest {

  HttpMethod method();

  String rawTarget();

  String rawPath();

  /** Raw query without leading '?', or null when no query was sent. */
  String rawQuery();

  Headers headers();

  /** Declared content length, or -1 when unknown. */
  long contentLength();

  /**
   * Returns the one-shot request body stream. Subsequent calls throw {@link IllegalStateException}.
   * Exceeding the configured body limit throws {@link LitheHttpException} with PAYLOAD_TOO_LARGE.
   */
  InputStream body();

  /** Remote peer address, or null when unavailable. */
  String remoteAddress();
}
