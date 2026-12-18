package io.nova.jdbc;

import java.sql.Connection;
import java.util.Optional;

/** Thread-bound connection used by JDBC operations participating in a local transaction. */
public final class ConnectionBinding {

  private static final ThreadLocal<Connection> CURRENT = new ThreadLocal<>();

  private ConnectionBinding() {}

  public static Optional<Connection> current() {
    return Optional.ofNullable(CURRENT.get());
  }

  public static void bind(Connection connection) {
    CURRENT.set(connection);
  }

  public static void unbind() {
    CURRENT.remove();
  }
}
