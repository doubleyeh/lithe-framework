package io.lithe.data.dialect.mysql;

import com.mysql.cj.jdbc.MysqlDataSource;
import io.lithe.data.DataConfigurationException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

/** Creates standard DataSource instances with MySQL streaming and batching parameters enforced. */
public final class MySqlDataSources {

  private MySqlDataSources() {}

  public static DataSource create(String jdbcUrl, String username, String password) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
    String normalized = configureStreamingUrl(jdbcUrl);
    MysqlDataSource dataSource = new MysqlDataSource();
    dataSource.setURL(normalized);
    dataSource.setUser(username);
    dataSource.setPassword(password);
    return dataSource;
  }

  /** Ensures useCursorFetch/useServerPrepStmts/rewriteBatchedStatements are enabled. */
  public static String configureStreamingUrl(String jdbcUrl) {
    if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:mysql:")) {
      throw new DataConfigurationException("JDBC URL must start with jdbc:mysql:");
    }
    String base = jdbcUrl;
    String query = "";
    int q = jdbcUrl.indexOf('?');
    if (q >= 0) {
      base = jdbcUrl.substring(0, q);
      query = jdbcUrl.substring(q + 1);
    }
    Map<String, String> params = new LinkedHashMap<>();
    if (!query.isEmpty()) {
      for (String part : query.split("&")) {
        if (part.isEmpty()) continue;
        int eq = part.indexOf('=');
        if (eq < 0) params.put(part, "");
        else params.put(part.substring(0, eq), part.substring(eq + 1));
      }
    }
    params.remove("useCursorFetch");
    params.remove("useServerPrepStmts");
    params.remove("rewriteBatchedStatements");
    params.put("useCursorFetch", "true");
    params.put("useServerPrepStmts", "true");
    params.put("rewriteBatchedStatements", "true");
    StringBuilder out = new StringBuilder(base).append('?');
    boolean first = true;
    for (Map.Entry<String, String> entry : params.entrySet()) {
      if (!first) out.append('&');
      first = false;
      out.append(entry.getKey());
      if (!entry.getValue().isEmpty()) out.append('=').append(entry.getValue());
    }
    return out.toString();
  }
}
