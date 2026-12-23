package io.lithe.http;

import java.util.List;
import java.util.Objects;

/** Immutable multi-value HTTP header. */
public final class Header {

  private final String name;
  private final List<String> values;

  public Header(String name, List<String> values) {
    this.name = Objects.requireNonNull(name, "name");
    this.values = List.copyOf(Objects.requireNonNull(values, "values"));
  }

  public String name() {
    return name;
  }

  public List<String> values() {
    return values;
  }
}
