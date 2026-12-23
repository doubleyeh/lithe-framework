package io.lithe.router;

import java.util.Arrays;
import java.util.Objects;

final class SimplePathParams implements PathParams {

  private final String[] names;
  private final String[] values;

  SimplePathParams(String[] names, String[] values) {
    this.names = Arrays.copyOf(Objects.requireNonNull(names, "names"), names.length);
    this.values = Arrays.copyOf(Objects.requireNonNull(values, "values"), values.length);
  }

  @Override
  public int size() {
    return names.length;
  }

  @Override
  public String nameAt(int index) {
    if (index < 0 || index >= names.length) {
      throw new IndexOutOfBoundsException("index out of range: " + index);
    }
    return names[index];
  }

  @Override
  public String valueAt(int index) {
    if (index < 0 || index >= values.length) {
      throw new IndexOutOfBoundsException("index out of range: " + index);
    }
    return values[index];
  }

  @Override
  public String get(String name) {
    Objects.requireNonNull(name, "name");
    for (int i = 0; i < names.length; i++) {
      if (names[i].equals(name)) {
        return values[i];
      }
    }
    return null;
  }
}
