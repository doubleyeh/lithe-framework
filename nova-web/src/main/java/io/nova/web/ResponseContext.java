package io.nova.web;

import io.nova.json.NovaJsonException;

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
