package io.lithe.data;

/** Transport-neutral parameter binding contract used by custom TypeHandler implementations. */
public interface ParameterBinder {
  void bind(Object value);

  void bind(Object value, int jdbcType);

  void bindNull(int jdbcType);
}
