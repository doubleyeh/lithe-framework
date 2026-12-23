package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.MappingException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JdbcResultRowMoreTest {

  private static JdbcResultRow row(Map<String, Object> values, boolean throwSql) {
    List<String> names = List.copyOf(values.keySet());
    ResultSetMetaData metadata =
        (ResultSetMetaData)
            Proxy.newProxyInstance(
                JdbcResultRowMoreTest.class.getClassLoader(),
                new Class<?>[] {ResultSetMetaData.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getColumnCount" -> names.size();
                      case "getColumnLabel" -> names.get((Integer) a[0] - 1);
                      default -> null;
                    });
    ResultSet rs =
        (ResultSet)
            Proxy.newProxyInstance(
                JdbcResultRowMoreTest.class.getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (p, m, a) -> {
                  if (throwSql
                      && (m.getName().equals("getObject") || m.getName().equals("getTimestamp"))) {
                    throw new SQLException("boom");
                  }
                  return switch (m.getName()) {
                    case "getObject" -> values.get(names.get((Integer) a[0] - 1));
                    case "wasNull" -> false;
                    case "getTimestamp" -> {
                      Object v = values.get(names.get((Integer) a[0] - 1));
                      yield v instanceof java.sql.Timestamp ts ? ts : null;
                    }
                    default -> null;
                  };
                });
    return new JdbcResultRow(rs, ColumnResolver.of(metadata), null);
  }

  @Test
  void numericConversionsFromNumbersAndLossyValues() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("integer", 2);
    values.put("stringLong", "123");
    values.put("stringDec", "12.34");
    values.put("lossyFloat", new BigDecimal("16777217"));
    values.put("lossyDouble", new BigDecimal("1.0000000000000000001"));
    values.put("boolean", true);
    values.put("bigInt", 3_000_000_000L);
    JdbcResultRow row = row(values, false);
    assertEquals(2.0f, row.getFloat("integer"));
    assertEquals(2.0d, row.getDouble("integer"));
    assertEquals(123L, row.getLong("stringLong"));
    assertEquals(new BigDecimal("12.34"), row.getBigDecimal("stringDec"));
    assertThrows(MappingException.class, () -> row.getFloat("lossyFloat"));
    assertThrows(MappingException.class, () -> row.getDouble("lossyDouble"));
    assertThrows(MappingException.class, () -> row.getLong("boolean"));
    assertThrows(MappingException.class, () -> row.getBigDecimal("boolean"));
    assertThrows(MappingException.class, () -> row.getInteger("bigInt"));
  }

  @Test
  void sqlErrorsBecomeMappingException() {
    JdbcResultRow row = row(Map.of("a", 1), true);
    assertThrows(MappingException.class, () -> row.getString("a"));
    assertThrows(MappingException.class, () -> row.getInstant("a"));
  }
}
