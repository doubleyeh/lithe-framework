package io.lithe.http;

import java.time.Duration;

/** Transport-neutral HTTP server handle with staged shutdown. */
public interface HttpServer {

  /** Starts listening and accepting requests synchronously. Supports port 0. */
  void start() throws LitheHttpException;

  /** Returns the actual bound port; valid after successful start. */
  int port();

  HttpServerState state();

  /** Stops accepting new connections/requests without terminating in-flight requests. */
  void stopAccepting();

  /**
   * Waits for in-flight requests to finish.
   *
   * @param timeout non-null, non-negative wait bound
   * @return true when fully drained, false on timeout
   */
  boolean awaitDrained(Duration timeout);

  /** Force-closes remaining requests, releases adapter resources and executor. Idempotent. */
  void close();

  /** Immediately terminates active connections and releases resources. Idempotent. */
  void abort();
}
