package io.lithe.data;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** SQL execution diagnostic event; parameters are an immutable snapshot when provided. */
public record SqlEvent(
    String sql, Duration duration, boolean success, List<Object> parameters, int batchSize) {

  public SqlEvent(String sql, Duration duration, boolean success) {
    this(sql, duration, success, List.of(), 0);
  }

  public SqlEvent(String sql, Duration duration, boolean success, List<Object> parameters) {
    this(sql, duration, success, parameters, 0);
  }

  public SqlEvent {
    parameters =
        parameters == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(parameters));
    if (batchSize < 0) {
      throw new IllegalArgumentException("batchSize must not be negative");
    }
  }
}
