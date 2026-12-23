package io.lithe.data.query;

import java.util.List;

/** Immutable page result. */
public record PageResult<T>(List<T> content, long totalElements, int page, int size) {
  public PageResult {
    content = List.copyOf(content);
  }

  public int totalPages() {
    return size == 0 ? 0 : (int) ((totalElements + size - 1) / size);
  }

  public boolean hasNext() {
    return (long) (page + 1) * size < totalElements;
  }
}
