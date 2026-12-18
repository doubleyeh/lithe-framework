package io.nova.http;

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
}
