package io.lithe.data;

import java.util.Objects;

/** Wrapper for explicit JDBC type, NULL, or TypeHandler parameter binding. */
public final class SqlParameter {

  private final Object value;
  private final Integer jdbcType;
  private final TypeHandler<?> typeHandler;

  private SqlParameter(Object value, Integer jdbcType, TypeHandler<?> typeHandler) {
    this.value = value;
    this.jdbcType = jdbcType;
    this.typeHandler = typeHandler;
  }

  public static SqlParameter of(Object value) {
    return new SqlParameter(value, null, null);
  }

  public static SqlParameter of(Object value, int jdbcType) {
    return new SqlParameter(value, jdbcType, null);
  }

  public static SqlParameter ofNull(int jdbcType) {
    return new SqlParameter(null, jdbcType, null);
  }

  public static <T> SqlParameter of(T value, TypeHandler<? super T> typeHandler) {
    return new SqlParameter(value, null, Objects.requireNonNull(typeHandler, "typeHandler"));
  }

  public Object value() {
    return value;
  }

  public Integer jdbcType() {
    return jdbcType;
  }

  public TypeHandler<?> typeHandler() {
    return typeHandler;
  }
}
