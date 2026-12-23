package io.lithe.data.query;

/** Immutable zero-based page request. */
public record PageRequest(int page, int size) {
  public PageRequest {
    if (page < 0) throw new IllegalArgumentException("page must not be negative");
    if (size <= 0) throw new IllegalArgumentException("size must be greater than zero");
  }

  public long offset() {
    return (long) page * size;
  }
}
