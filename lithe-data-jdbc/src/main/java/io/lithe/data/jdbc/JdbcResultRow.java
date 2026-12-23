package io.lithe.data.jdbc;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;
import io.lithe.data.TypeHandler;
import io.lithe.data.TypeHandlerRegistry;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

final class JdbcResultRow implements ResultRow {

  private final ResultSet resultSet;
  private final ColumnResolver columns;
  private final TypeHandlerRegistry typeHandlers;

  JdbcResultRow(ResultSet resultSet, ColumnResolver columns, TypeHandlerRegistry typeHandlers) {
    this.resultSet = resultSet;
    this.columns = columns;
    this.typeHandlers = typeHandlers;
  }

  private Object raw(String column) {
    try {
      int index = columns.index(column);
      Object value = resultSet.getObject(index);
      return resultSet.wasNull() ? null : value;
    } catch (SQLException ex) {
      throw new MappingException("failed to read column '" + column + "': " + ex.getMessage(), ex);
    }
  }

  @Override
  public boolean isNull(String column) {
    return raw(column) == null;
  }

  @Override
  public Object getObject(String column) {
    return raw(column);
  }

  @Override
  public String getString(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof String string) return string;
    if (value instanceof byte[] bytes)
      return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    return value.toString();
  }

  @Override
  public Byte getByte(String column) {
    Object value = raw(column);
    if (value == null) return null;
    long result = exactLong(value, column);
    if (result < Byte.MIN_VALUE || result > Byte.MAX_VALUE) {
      throw new MappingException("column '" + column + "' value out of byte range: " + value);
    }
    return (byte) result;
  }

  @Override
  public Short getShort(String column) {
    Object value = raw(column);
    if (value == null) return null;
    long result = exactLong(value, column);
    if (result < Short.MIN_VALUE || result > Short.MAX_VALUE) {
      throw new MappingException("column '" + column + "' value out of short range: " + value);
    }
    return (short) result;
  }

  @Override
  public Integer getInteger(String column) {
    Object value = raw(column);
    if (value == null) return null;
    long result = exactLong(value, column);
    if (result < Integer.MIN_VALUE || result > Integer.MAX_VALUE) {
      throw new MappingException("column '" + column + "' value out of integer range: " + value);
    }
    return (int) result;
  }

  @Override
  public Long getLong(String column) {
    Object value = raw(column);
    if (value == null) return null;
    return exactLong(value, column);
  }

  @Override
  public Float getFloat(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof Float f) return f;
    try {
      if (value instanceof BigDecimal decimal) {
        float candidate = decimal.floatValue();
        if (Float.isFinite(candidate)
            && new BigDecimal(Float.toString(candidate)).compareTo(decimal) == 0) {
          return candidate;
        }
      } else if (value instanceof Number number) {
        BigDecimal decimal = new BigDecimal(number.toString());
        float candidate = decimal.floatValue();
        if (Float.isFinite(candidate)
            && new BigDecimal(Float.toString(candidate)).compareTo(decimal) == 0) {
          return candidate;
        }
      } else if (value instanceof String string) {
        BigDecimal decimal = new BigDecimal(string);
        float candidate = decimal.floatValue();
        if (Float.isFinite(candidate)
            && new BigDecimal(Float.toString(candidate)).compareTo(decimal) == 0) {
          return candidate;
        }
      }
    } catch (NumberFormatException ex) {
      throw new MappingException("invalid float in column '" + column + "': " + value, ex);
    }
    throw new MappingException(
        "column '" + column + "' cannot be represented as float without loss: " + value);
  }

  @Override
  public Double getDouble(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof Double d) return d;
    try {
      if (value instanceof BigDecimal decimal) {
        double candidate = decimal.doubleValue();
        if (Double.isFinite(candidate)
            && new BigDecimal(Double.toString(candidate)).compareTo(decimal) == 0) {
          return candidate;
        }
      } else if (value instanceof Number number) {
        BigDecimal decimal = new BigDecimal(number.toString());
        double candidate = decimal.doubleValue();
        if (Double.isFinite(candidate)
            && new BigDecimal(Double.toString(candidate)).compareTo(decimal) == 0) {
          return candidate;
        }
      } else if (value instanceof String string) {
        BigDecimal decimal = new BigDecimal(string);
        double candidate = decimal.doubleValue();
        if (Double.isFinite(candidate)
            && new BigDecimal(Double.toString(candidate)).compareTo(decimal) == 0) {
          return candidate;
        }
      }
    } catch (NumberFormatException ex) {
      throw new MappingException("invalid double in column '" + column + "': " + value, ex);
    }
    throw new MappingException(
        "column '" + column + "' cannot be represented as double without loss: " + value);
  }

  private static long exactLong(Object value, String column) {
    try {
      if (value instanceof Long
          || value instanceof Integer
          || value instanceof Short
          || value instanceof Byte) {
        return ((Number) value).longValue();
      }
      if (value instanceof BigDecimal decimal) return decimal.longValueExact();
      if (value instanceof BigInteger integer) return integer.longValueExact();
      if (value instanceof Number number) return new BigDecimal(number.toString()).longValueExact();
      if (value instanceof String string) return new BigDecimal(string).longValueExact();
    } catch (ArithmeticException | NumberFormatException ex) {
      throw new MappingException(
          "column '" + column + "' cannot be represented as long without loss: " + value, ex);
    }
    throw new MappingException("column '" + column + "' is not numeric: " + value);
  }

  @Override
  public BigDecimal getBigDecimal(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof BigDecimal decimal) return decimal;
    if (value instanceof Number number) return new BigDecimal(number.toString());
    if (value instanceof String string) {
      try {
        return new BigDecimal(string);
      } catch (NumberFormatException ex) {
        throw new MappingException("invalid decimal in column '" + column + "': " + value, ex);
      }
    }
    throw new MappingException("column '" + column + "' is not decimal: " + value);
  }

  @Override
  public Boolean getBoolean(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof Boolean bool) return bool;
    if (value instanceof Number number) return number.intValue() != 0;
    if (value instanceof String string) {
      if ("true".equalsIgnoreCase(string) || "1".equals(string)) return Boolean.TRUE;
      if ("false".equalsIgnoreCase(string) || "0".equals(string)) return Boolean.FALSE;
    }
    throw new MappingException("column '" + column + "' is not boolean: " + value);
  }

  @Override
  public byte[] getBytes(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof byte[] bytes) return bytes.clone();
    throw new MappingException("column '" + column + "' is not binary: " + value);
  }

  @Override
  public LocalDate getLocalDate(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof LocalDate date) return date;
    if (value instanceof java.sql.Date date) return date.toLocalDate();
    if (value instanceof LocalDateTime dateTime) return dateTime.toLocalDate();
    throw new MappingException("column '" + column + "' is not a date: " + value);
  }

  @Override
  public LocalTime getLocalTime(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof LocalTime time) return time;
    if (value instanceof java.sql.Time time) return time.toLocalTime();
    if (value instanceof LocalDateTime dateTime) return dateTime.toLocalTime();
    throw new MappingException("column '" + column + "' is not a time: " + value);
  }

  @Override
  public LocalDateTime getLocalDateTime(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof LocalDateTime dateTime) return dateTime;
    if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime();
    if (value instanceof LocalDate date) return date.atStartOfDay();
    throw new MappingException("column '" + column + "' is not a datetime: " + value);
  }

  @Override
  public Instant getInstant(String column) {
    try {
      int index = columns.index(column);
      Timestamp timestamp = resultSet.getTimestamp(index);
      return timestamp == null ? null : timestamp.toInstant();
    } catch (SQLException ex) {
      throw new MappingException(
          "failed to read instant column '" + column + "': " + ex.getMessage(), ex);
    }
  }

  @Override
  public OffsetDateTime getOffsetDateTime(String column) {
    Object value = raw(column);
    if (value == null) return null;
    if (value instanceof OffsetDateTime offsetDateTime) return offsetDateTime;
    if (value instanceof Timestamp timestamp) return timestamp.toInstant().atOffset(ZoneOffset.UTC);
    if (value instanceof LocalDateTime dateTime) return dateTime.atOffset(ZoneOffset.UTC);
    if (value instanceof Instant instant) return instant.atOffset(ZoneOffset.UTC);
    throw new MappingException("column '" + column + "' is not an offset datetime: " + value);
  }

  @Override
  public UUID getUuid(String column) {
    Object value = raw(column);
    if (value == null) return null;
    try {
      if (value instanceof UUID uuid) return uuid;
      if (value instanceof byte[] bytes && bytes.length == 16) {
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
      }
      return UUID.fromString(value.toString());
    } catch (IllegalArgumentException ex) {
      throw new MappingException("invalid UUID in column '" + column + "': " + value, ex);
    }
  }

  @Override
  public Object getObject(int columnIndex) {
    return getObject(columns.label(columnIndex));
  }

  @Override
  public String getString(int columnIndex) {
    return getString(columns.label(columnIndex));
  }

  @Override
  public <T> T get(int columnIndex, Class<T> type) {
    return get(columns.label(columnIndex), type);
  }

  @Override
  @SuppressWarnings({"unchecked", "rawtypes"})
  public <T> T get(String column, Class<T> type) {
    if (typeHandlers != null) {
      TypeHandler<T> registered = typeHandlers.find(type).orElse(null);
      if (registered != null) {
        return registered.read(this, column);
      }
    }
    if (type == String.class) return (T) getString(column);
    if (type == Byte.class || type == byte.class) return (T) getByte(column);
    if (type == Short.class || type == short.class) return (T) getShort(column);
    if (type == Integer.class || type == int.class) return (T) getInteger(column);
    if (type == Long.class || type == long.class) return (T) getLong(column);
    if (type == Float.class || type == float.class) return (T) getFloat(column);
    if (type == Double.class || type == double.class) return (T) getDouble(column);
    if (type == BigDecimal.class) return (T) getBigDecimal(column);
    if (type == Boolean.class || type == boolean.class) return (T) getBoolean(column);
    if (type == byte[].class) return (T) getBytes(column);
    if (type == LocalDate.class) return (T) getLocalDate(column);
    if (type == LocalTime.class) return (T) getLocalTime(column);
    if (type == LocalDateTime.class) return (T) getLocalDateTime(column);
    if (type == Instant.class) return (T) getInstant(column);
    if (type == OffsetDateTime.class) return (T) getOffsetDateTime(column);
    if (type == UUID.class) return (T) getUuid(column);
    if (type.isEnum()) {
      String value = getString(column);
      if (value == null) return null;
      try {
        return (T) Enum.valueOf((Class<? extends Enum>) type, value);
      } catch (IllegalArgumentException ex) {
        throw new MappingException(
            "invalid enum value '" + value + "' for column '" + column + "'", ex);
      }
    }
    throw new MappingException(
        "unsupported mapping type " + type.getName() + " for column '" + column + "'");
  }
}
