package io.nova.jdbc;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;

/** Simple non-pooled JDBC connection provider. */
public final class DriverManagerConnectionProvider implements ConnectionProvider {

  private final String url;
  private final String username;
  private final String password;
  private final String driverClassName;

  public DriverManagerConnectionProvider(JdbcConfig config) {
    Objects.requireNonNull(config, "config");
    this.url = config.url();
    this.username = config.username();
    this.password = config.password();
    this.driverClassName = config.driverClassName();
    if (driverClassName != null && !driverClassName.isBlank()) {
      try {
        Class.forName(driverClassName);
      } catch (ClassNotFoundException ex) {
        throw new NovaDataException(
            NovaDataException.Reason.INVALID_CONFIGURATION,
            "JDBC driver not found: " + driverClassName,
            ex);
      }
    }
  }

  @Override
  public Connection getConnection() throws SQLException {
    if (username.isEmpty() && password.isEmpty()) {
      return DriverManager.getConnection(url);
    }
    return DriverManager.getConnection(url, username, password);
  }

  @Override
  public void close() {}
}
