package io.lithe.data;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable generated key results with explicit failure when a single key is requested ambiguously.
 */
public final class GeneratedKeys {

  private final List<Map<String, Object>> rows;

  public GeneratedKeys(List<Map<String, Object>> rows) {
    this.rows = java.util.List.copyOf(java.util.Objects.requireNonNull(rows, "rows"));
  }

  public List<Map<String, Object>> rows() {
    return rows;
  }

  public boolean isEmpty() {
    return rows.isEmpty();
  }

  public int size() {
    return rows.size();
  }

  public Optional<Long> optionalSingleKey() {
    if (rows.isEmpty()) return Optional.empty();
    if (rows.size() != 1 || rows.get(0).size() != 1) {
      throw new DataAccessException("generated keys do not contain exactly one key value");
    }
    Object value = rows.get(0).values().iterator().next();
    if (value == null) return Optional.empty();
    if (value instanceof Number number) return Optional.of(number.longValue());
    try {
      return Optional.of(Long.parseLong(value.toString()));
    } catch (NumberFormatException ex) {
      throw new DataAccessException("generated key is not numeric: " + value, ex);
    }
  }

  public long singleKey() {
    return optionalSingleKey()
        .orElseThrow(() -> new DataAccessException("generated key is missing"));
  }
}
