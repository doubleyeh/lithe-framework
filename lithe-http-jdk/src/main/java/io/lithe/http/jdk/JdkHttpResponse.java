package io.lithe.http.jdk;

import com.sun.net.httpserver.HttpExchange;
import io.lithe.common.HttpMethod;
import io.lithe.http.HttpResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class JdkHttpResponse implements HttpResponse {

  private final HttpExchange exchange;
  private final HttpMethod requestMethod;
  private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
  private final Map<String, List<String>> headers = new LinkedHashMap<>();
  private int status = 200;
  private boolean committed;
  private boolean aborted;

  // Streaming state: once a stream is opened, body bytes go directly to the exchange.
  private OutputStream stream;
  private boolean streaming;
  private boolean streamFinished;

  JdkHttpResponse(HttpExchange exchange, HttpMethod requestMethod) {
    this.exchange = exchange;
    this.requestMethod = requestMethod;
  }

  @Override
  public synchronized void setStatus(int statusCode) {
    if (committed) {
      throw new IllegalStateException("response is already committed");
    }
    if (statusCode < 100 || statusCode > 599) {
      throw new IllegalArgumentException("invalid HTTP status: " + statusCode);
    }
    this.status = statusCode;
  }

  @Override
  public synchronized int status() {
    return status;
  }

  @Override
  public synchronized void setHeader(String name, String value) {
    validateMutable();
    validateHeader(name, value);
    headers.keySet().removeIf(key -> key.equalsIgnoreCase(name));
    List<String> values = new ArrayList<>();
    values.add(value);
    headers.put(name, values);
  }

  @Override
  public synchronized void addHeader(String name, String value) {
    validateMutable();
    validateHeader(name, value);
    String existingKey = null;
    for (String key : headers.keySet()) {
      if (key.equalsIgnoreCase(name)) {
        existingKey = key;
        break;
      }
    }
    if (existingKey == null) {
      List<String> values = new ArrayList<>();
      values.add(value);
      headers.put(name, values);
    } else {
      headers.get(existingKey).add(value);
    }
  }

  private void validateMutable() {
    if (committed) {
      throw new IllegalStateException("response is already committed");
    }
  }

  private static void validateHeader(String name, String value) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(value, "value");
    if (name.isEmpty()) {
      throw new IllegalArgumentException("header name must not be empty");
    }
    for (int i = 0; i < name.length(); i++) {
      char ch = name.charAt(i);
      boolean tokenChar =
          (ch >= 'a' && ch <= 'z')
              || (ch >= 'A' && ch <= 'Z')
              || (ch >= '0' && ch <= '9')
              || "!#$%&'*+-.^_`|~".indexOf(ch) >= 0;
      if (!tokenChar) {
        throw new IllegalArgumentException("invalid header name: " + name);
      }
    }
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\r' || ch == '\n') {
        throw new IllegalArgumentException("invalid header value");
      }
    }
  }

  @Override
  public synchronized void write(byte[] data) {
    Objects.requireNonNull(data, "data");
    if (aborted) {
      throw new IllegalStateException("response has been aborted");
    }
    if (streaming) {
      writeChunkInternal(data);
      return;
    }
    committed = true;
    buffer.writeBytes(data);
  }

  @Override
  public synchronized void commit() {
    if (aborted) {
      throw new IllegalStateException("response has been aborted");
    }
    if (committed) {
      throw new IllegalStateException("response is already committed");
    }
    committed = true;
  }

  @Override
  public synchronized boolean isCommitted() {
    return committed;
  }

  @Override
  public synchronized void startStreaming(String contentType) {
    if (aborted) {
      throw new IllegalStateException("response has been aborted");
    }
    if (committed) {
      throw new IllegalStateException("response is already committed");
    }
    if (contentType != null && !hasHeader("Content-Type")) {
      headers.put("Content-Type", List.of(contentType));
    }
    openStream();
  }

  @Override
  public synchronized void writeChunk(byte[] data) {
    Objects.requireNonNull(data, "data");
    if (aborted) {
      throw new IllegalStateException("response has been aborted");
    }
    if (!committed) {
      openStream();
    }
    if (!streaming) {
      throw new IllegalStateException("response is already committed");
    }
    if (streamFinished) {
      throw new IllegalStateException("response streaming is already finished");
    }
    writeChunkInternal(data);
  }

  @Override
  public synchronized void finishStreaming() {
    if (aborted || streamFinished) {
      return;
    }
    if (!streaming) {
      // Buffered response: leave the actual write to finish(), which preserves HEAD/204/304
      // no-body semantics and Content-Length.
      committed = true;
      return;
    }
    streamFinished = true;
    closeStreamQuietly();
  }

  /** Opens the chunked response stream; caller must hold this monitor. */
  private void openStream() {
    try {
      applyHeaders();
      exchange.sendResponseHeaders(status, 0);
      stream = exchange.getResponseBody();
      streaming = true;
      committed = true;
    } catch (IOException ex) {
      abortInternal();
      throw new LitheStreamException("failed to start streaming response", ex);
    }
  }

  private void applyHeaders() {
    var responseHeaders = exchange.getResponseHeaders();
    for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
      responseHeaders.remove(entry.getKey());
      for (String value : entry.getValue()) {
        responseHeaders.add(entry.getKey(), value);
      }
    }
  }

  /** Writes one chunk; caller must hold this monitor. */
  private void writeChunkInternal(byte[] data) {
    if (streamFinished) {
      throw new IllegalStateException("response streaming is already finished");
    }
    try {
      stream.write(data);
      stream.flush();
    } catch (IOException ex) {
      abortInternal();
      throw new LitheStreamException("failed to write response chunk", ex);
    }
  }

  private boolean hasHeader(String name) {
    for (String key : headers.keySet()) {
      if (key.equalsIgnoreCase(name)) {
        return true;
      }
    }
    return false;
  }

  private void closeStreamQuietly() {
    OutputStream out = stream;
    stream = null;
    if (out != null) {
      try {
        out.close();
      } catch (IOException ignored) {
        // Client disconnected mid-stream.
      }
    }
  }

  private void abortInternal() {
    aborted = true;
    committed = true;
    closeStreamQuietly();
    exchange.close();
  }

  @Override
  public void abort() {
    synchronized (this) {
      if (aborted) {
        return;
      }
      aborted = true;
      committed = true;
      closeStreamQuietly();
    }
    exchange.close();
  }

  void finish() {
    byte[] body;
    int code;
    List<Map.Entry<String, List<String>>> headerSnapshot = new ArrayList<>();
    synchronized (this) {
      if (aborted) {
        return;
      }
      if (streaming) {
        // Streaming responses own their lifecycle; make sure the terminal chunk is written.
        finishStreaming();
        exchange.close();
        return;
      }
      body = buffer.toByteArray();
      code = status;
      for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
        headerSnapshot.add(Map.entry(entry.getKey(), List.copyOf(entry.getValue())));
      }
    }
    try {
      var responseHeaders = exchange.getResponseHeaders();
      for (Map.Entry<String, List<String>> entry : headerSnapshot) {
        for (String value : entry.getValue()) {
          responseHeaders.add(entry.getKey(), value);
        }
      }
      boolean noBody =
          requestMethod == HttpMethod.HEAD || code == 204 || code == 304 || body.length == 0;
      if (noBody) {
        exchange.sendResponseHeaders(code, -1);
        exchange.close();
        return;
      }
      exchange.sendResponseHeaders(code, body.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(body);
      }
    } catch (IOException ignored) {
      // Client disconnected or exchange was closed concurrently.
    } finally {
      exchange.close();
    }
  }

  /** Internal unchecked exception for transport-level streaming failures. */
  static final class LitheStreamException extends RuntimeException {
    LitheStreamException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
