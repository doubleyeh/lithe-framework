package io.lithe.http.jdk;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.lithe.common.HttpMethod;
import io.lithe.http.HttpHandler;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.HttpServerState;
import io.lithe.http.LitheHttpException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

final class JdkHttpServer implements io.lithe.http.HttpServer {

  private final HttpServerConfig config;
  private final HttpHandler handler;
  private final Set<HttpExchange> activeExchanges = ConcurrentHashMap.newKeySet();
  private final ReentrantLock drainLock = new ReentrantLock();
  private final Condition drained = drainLock.newCondition();

  private volatile HttpServerState state = HttpServerState.NEW;
  private volatile HttpServer delegate;
  private volatile ExecutorService executor;
  private volatile int boundPort = -1;
  private volatile Thread stopThread;

  JdkHttpServer(HttpServerConfig config, HttpHandler handler) {
    this.config = config;
    this.handler = handler;
  }

  @Override
  public synchronized void start() {
    if (state != HttpServerState.NEW) {
      throw new IllegalStateException("server can only be started from NEW state");
    }
    HttpServer created = null;
    ExecutorService createdExecutor = null;
    try {
      InetSocketAddress address = new InetSocketAddress(config.host(), config.port());
      created = HttpServer.create(address, 0);
      createdExecutor = Executors.newVirtualThreadPerTaskExecutor();
      created.setExecutor(createdExecutor);
      created.createContext("/", this::handleExchange);
      created.start();
      this.delegate = created;
      this.executor = createdExecutor;
      this.boundPort = created.getAddress().getPort();
      this.state = HttpServerState.RUNNING;
    } catch (IOException | RuntimeException ex) {
      if (created != null) {
        try {
          created.stop(0);
        } catch (RuntimeException ignored) {
          // Best-effort cleanup.
        }
      }
      if (createdExecutor != null) {
        createdExecutor.shutdownNow();
      }
      this.state = HttpServerState.FAILED;
      throw new LitheHttpException(
          LitheHttpException.Reason.START_FAILED, "failed to start JDK HTTP server", ex);
    }
  }

  @Override
  public int port() {
    if (boundPort < 0) {
      throw new IllegalStateException("server has not been started");
    }
    return boundPort;
  }

  @Override
  public HttpServerState state() {
    return state;
  }

  private void handleExchange(HttpExchange exchange) {
    if (state != HttpServerState.RUNNING) {
      exchange.close();
      return;
    }
    HttpMethod method = HttpMethod.tryParse(exchange.getRequestMethod()).orElse(null);
    if (method == null) {
      sendUnknownMethod(exchange);
      return;
    }
    activeExchanges.add(exchange);
    signalIfDrained();
    try {
      JdkHttpRequest request = new JdkHttpRequest(exchange, method, config.maxRequestBodySize());
      JdkHttpResponse response = new JdkHttpResponse(exchange, method);
      try {
        handler.handle(request, response);
        response.finish();
      } catch (Throwable failure) {
        response.abort();
      }
    } finally {
      activeExchanges.remove(exchange);
      signalIfDrained();
    }
  }

  private void sendUnknownMethod(HttpExchange exchange) {
    try {
      byte[] body =
          "{\"status\":405,\"code\":\"METHOD_NOT_ALLOWED\",\"message\":\"Method not allowed\"}"
              .getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.getResponseHeaders().set("Allow", "GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS");
      exchange.sendResponseHeaders(405, body.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(body);
      }
    } catch (IOException ignored) {
      // Client disconnected.
    } finally {
      exchange.close();
    }
  }

  @Override
  public synchronized void stopAccepting() {
    if (state == HttpServerState.RUNNING) {
      state = HttpServerState.STOPPING;
      HttpServer server = delegate;
      int delaySeconds =
          (int) Math.max(1L, (long) Math.ceil(config.shutdownTimeout().toMillis() / 1000.0));
      Thread thread =
          Thread.ofVirtual()
              .name("lithe-jdk-http-stop")
              .start(
                  () -> {
                    try {
                      server.stop(delaySeconds);
                    } catch (RuntimeException ignored) {
                      // Already stopped or closed concurrently.
                    }
                  });
      this.stopThread = thread;
    }
  }

  @Override
  public boolean awaitDrained(Duration timeout) {
    Objects.requireNonNull(timeout, "timeout");
    if (timeout.isNegative()) {
      throw new IllegalArgumentException("timeout must not be negative");
    }
    if (state == HttpServerState.NEW || state == HttpServerState.STOPPED) {
      return true;
    }
    long remainingNanos = timeout.toNanos();
    drainLock.lock();
    try {
      while (!activeExchanges.isEmpty()) {
        if (remainingNanos <= 0) {
          return false;
        }
        remainingNanos = drained.awaitNanos(remainingNanos);
      }
      return true;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return activeExchanges.isEmpty();
    } finally {
      drainLock.unlock();
    }
  }

  private void signalIfDrained() {
    if (activeExchanges.isEmpty()) {
      drainLock.lock();
      try {
        drained.signalAll();
      } finally {
        drainLock.unlock();
      }
    }
  }

  @Override
  public void close() {
    if (state == HttpServerState.NEW || state == HttpServerState.FAILED) {
      cleanupExecutor();
      state = HttpServerState.STOPPED;
      return;
    }
    stopAccepting();
    forceTerminate();
  }

  @Override
  public void abort() {
    if (state == HttpServerState.STOPPED) {
      return;
    }
    if (state == HttpServerState.NEW || state == HttpServerState.FAILED) {
      cleanupExecutor();
      state = HttpServerState.STOPPED;
      return;
    }
    if (state == HttpServerState.RUNNING) {
      state = HttpServerState.STOPPING;
      HttpServer server = delegate;
      if (server != null) {
        try {
          server.stop(0);
        } catch (RuntimeException ignored) {
          // Best effort.
        }
      }
    }
    forceTerminate();
  }

  private synchronized void forceTerminate() {
    if (state == HttpServerState.STOPPED) {
      cleanupExecutor();
      return;
    }
    for (HttpExchange exchange : new ArrayList<>(activeExchanges)) {
      try {
        exchange.close();
      } catch (RuntimeException ignored) {
        // Continue closing remaining exchanges.
      }
    }
    activeExchanges.clear();
    signalIfDrainedLocked();
    cleanupExecutor();
    Thread thread = stopThread;
    if (thread != null && thread != Thread.currentThread()) {
      try {
        thread.join(TimeUnit.SECONDS.toMillis(5));
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
    state = HttpServerState.STOPPED;
  }

  private void cleanupExecutor() {
    ExecutorService service = executor;
    if (service != null) {
      service.shutdownNow();
      try {
        service.awaitTermination(100, TimeUnit.MILLISECONDS);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private void signalIfDrainedLocked() {
    drainLock.lock();
    try {
      if (activeExchanges.isEmpty()) {
        drained.signalAll();
      }
    } finally {
      drainLock.unlock();
    }
  }
}
