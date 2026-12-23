package io.lithe.http.jdk;

import com.sun.net.httpserver.HttpExchange;
import io.lithe.common.HttpMethod;
import io.lithe.http.Header;
import io.lithe.http.Headers;
import io.lithe.http.HttpRequest;
import io.lithe.http.LitheHttpException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class JdkHttpRequest implements HttpRequest {

  private final HttpExchange exchange;
  private final HttpMethod method;
  private final String rawTarget;
  private final String rawPath;
  private final String rawQuery;
  private final Headers headers;
  private final long contentLength;
  private final long maxRequestBodySize;
  private boolean bodyAccessed;

  JdkHttpRequest(HttpExchange exchange, HttpMethod method, long maxRequestBodySize) {
    this.exchange = exchange;
    this.method = method;
    this.maxRequestBodySize = maxRequestBodySize;
    URI uri = exchange.getRequestURI();
    this.rawPath = uri.getRawPath() == null ? "" : uri.getRawPath();
    this.rawQuery = uri.getRawQuery();
    this.rawTarget = uri.toString();
    this.headers = parseHeaders(exchange.getRequestHeaders());
    this.contentLength = parseContentLength(this.headers);
  }

  private static Headers parseHeaders(Map<String, List<String>> source) {
    List<Header> parsed = new ArrayList<>();
    for (Map.Entry<String, List<String>> entry : source.entrySet()) {
      parsed.add(new Header(entry.getKey(), new ArrayList<>(entry.getValue())));
    }
    return new JdkHeaders(parsed);
  }

  private static long parseContentLength(Headers headers) {
    String value = headers.first("Content-Length");
    if (value == null) {
      return -1;
    }
    try {
      long length = Long.parseLong(value.trim());
      return length < 0 ? -1 : length;
    } catch (NumberFormatException ex) {
      return -1;
    }
  }

  @Override
  public HttpMethod method() {
    return method;
  }

  @Override
  public String rawTarget() {
    return rawTarget;
  }

  @Override
  public String rawPath() {
    return rawPath;
  }

  @Override
  public String rawQuery() {
    return rawQuery;
  }

  @Override
  public Headers headers() {
    return headers;
  }

  @Override
  public long contentLength() {
    return contentLength;
  }

  @Override
  public InputStream body() {
    if (bodyAccessed) {
      throw new IllegalStateException("request body can only be read once");
    }
    bodyAccessed = true;
    return new BoundedInputStream(exchange.getRequestBody(), maxRequestBodySize);
  }

  @Override
  public String remoteAddress() {
    if (exchange.getRemoteAddress() == null || exchange.getRemoteAddress().getAddress() == null) {
      return null;
    }
    return exchange.getRemoteAddress().getAddress().getHostAddress();
  }

  private static final class BoundedInputStream extends InputStream {
    private final InputStream delegate;
    private final long limit;
    private long count;

    private BoundedInputStream(InputStream delegate, long limit) {
      this.delegate = delegate;
      this.limit = limit;
    }

    @Override
    public int read() throws IOException {
      int value = delegate.read();
      if (value >= 0) {
        count++;
        if (count > limit) {
          throw tooLarge();
        }
      }
      return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      if (length == 0) {
        return 0;
      }
      long remaining = limit - count;
      int request = (int) Math.min(length, remaining + 1);
      int read = delegate.read(buffer, offset, request);
      if (read > 0) {
        count += read;
        if (count > limit) {
          throw tooLarge();
        }
      }
      return read;
    }

    private LitheHttpException tooLarge() {
      return new LitheHttpException(
          LitheHttpException.Reason.PAYLOAD_TOO_LARGE,
          "request body exceeds maximum size of " + limit + " bytes");
    }

    @Override
    public void close() throws IOException {
      delegate.close();
    }
  }
}
