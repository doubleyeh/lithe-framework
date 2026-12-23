package io.lithe.data.mapping;

import io.lithe.data.RowMapper;

/** Service-provider contract implemented by generated compile-time DTO mappers. */
public interface DtoMapperProvider<T> {

  enum Kind {
    RECORD,
    BEAN,
    CONSTRUCTOR
  }

  Class<T> dtoType();

  Kind kind();

  /** Parameter types for {@link Kind#CONSTRUCTOR}; empty for record and bean mappers. */
  default Class<?>[] constructorParameterTypes() {
    return new Class<?>[0];
  }

  RowMapper<T> mapper();
}
