package io.lithe.data;

/** Custom mapping SPI for reading a column and binding a parameter without JDBC type leakage. */
public interface TypeHandler<T> {
  T read(ResultRow row, String column);

  void bind(ParameterBinder binder, T value);
}
