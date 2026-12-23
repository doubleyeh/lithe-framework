package io.lithe.data.jdbc;

import io.lithe.data.MappingException;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class ColumnResolver {

  private final Map<String, Integer> exact = new HashMap<>();
  private final Map<String, Integer> lower = new HashMap<>();
  private final Map<Integer, String> labels = new HashMap<>();

  private ColumnResolver() {}

  static ColumnResolver of(ResultSetMetaData metadata) {
    ColumnResolver resolver = new ColumnResolver();
    try {
      for (int i = 1; i <= metadata.getColumnCount(); i++) {
        String label = metadata.getColumnLabel(i);
        if (label == null || label.isEmpty()) label = metadata.getColumnName(i);
        resolver.exact.putIfAbsent(label, i);
        resolver.lower.putIfAbsent(label.toLowerCase(Locale.ROOT), i);
        resolver.labels.put(i, label);
      }
    } catch (SQLException ex) {
      throw new MappingException("failed to read result metadata: " + ex.getMessage(), ex);
    }
    return resolver;
  }

  String label(int index) {
    String label = labels.get(index);
    if (label == null) throw new MappingException("unknown column index: " + index);
    return label;
  }

  int index(String column) {
    if (column == null) throw new MappingException("column name must not be null");
    Integer index = exact.get(column);
    if (index == null) index = lower.get(column.toLowerCase(Locale.ROOT));
    if (index == null) throw new MappingException("unknown result column: " + column);
    return index;
  }
}
