package io.lithe.http;

import java.util.List;

/** Immutable, case-insensitive, multi-value HTTP header view. */
public interface Headers {

  /** Returns all values for the header name, or an empty list when absent. */
  List<String> get(String name);

  /** Returns the first value for the header name, or null when absent. */
  String first(String name);

  boolean contains(String name);

  /** Returns all headers in original order. */
  List<Header> all();
}
