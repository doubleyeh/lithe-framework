package io.lithe.http.jdk;

import io.lithe.http.Header;
import io.lithe.http.Headers;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class JdkHeaders implements Headers {

  private final List<Header> headers;

  JdkHeaders(List<Header> headers) {
    this.headers = List.copyOf(Objects.requireNonNull(headers, "headers"));
  }

  @Override
  public List<String> get(String name) {
    Objects.requireNonNull(name, "name");
    List<String> values = new ArrayList<>();
    for (Header header : headers) {
      if (header.name().equalsIgnoreCase(name)) {
        values.addAll(header.values());
      }
    }
    return List.copyOf(values);
  }

  @Override
  public String first(String name) {
    List<String> values = get(name);
    return values.isEmpty() ? null : values.get(0);
  }

  @Override
  public boolean contains(String name) {
    return !get(name).isEmpty();
  }

  @Override
  public List<Header> all() {
    return headers;
  }
}
