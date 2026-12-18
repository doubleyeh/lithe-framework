package io.nova.jdbc;

import java.sql.Connection;
import java.sql.SQLException;

/** Connection acquisition SPI. */
public interface ConnectionProvider extends AutoCloseable {

  Connection getConnection() throws SQLException;

  @Override
  void close();
}
