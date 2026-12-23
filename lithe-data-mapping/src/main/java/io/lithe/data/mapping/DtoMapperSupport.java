package io.lithe.data.mapping;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;

/** Runtime helpers used by generated DTO mappers. */
public final class DtoMapperSupport {

  private DtoMapperSupport() {}

  /** Reads one column through the same strict error policy as the reflective mapper. */
  public static Object read(ResultRow row, String column, Class<?> type, String fieldName) {
    Object value;
    try {
      value = row.get(column, type);
    } catch (RuntimeException ex) {
      if (ex instanceof MappingException mapping) {
        throw mapping;
      }
      throw new MappingException("failed to map column '" + column + "' to " + fieldName, ex);
    }
    if (value == null && type.isPrimitive()) {
      throw new MappingException(
          "NULL column '" + column + "' cannot be assigned to primitive " + fieldName);
    }
    return value;
  }
}
