package io.lithe.data;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Transport-neutral current result row accessor; nullable getters return null for SQL NULL. */
public interface ResultRow {

  boolean isNull(String column);

  Object getObject(String column);

  String getString(String column);

  Byte getByte(String column);

  Short getShort(String column);

  Integer getInteger(String column);

  Long getLong(String column);

  Float getFloat(String column);

  Double getDouble(String column);

  BigDecimal getBigDecimal(String column);

  Boolean getBoolean(String column);

  byte[] getBytes(String column);

  LocalDate getLocalDate(String column);

  LocalTime getLocalTime(String column);

  LocalDateTime getLocalDateTime(String column);

  Instant getInstant(String column);

  OffsetDateTime getOffsetDateTime(String column);

  UUID getUuid(String column);

  <T> T get(String column, Class<T> type);

  /** Positional access using 1-based column index. */
  Object getObject(int columnIndex);

  /** Positional access using 1-based column index. */
  String getString(int columnIndex);

  /** Positional access using 1-based column index. */
  <T> T get(int columnIndex, Class<T> type);

  default <T> T get(String column, TypeHandler<T> handler) {
    return handler.read(this, column);
  }
}
