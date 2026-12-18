package io.nova.jdbc;

import java.util.ArrayList;
import java.util.List;

final class SqlParameterParser {

  private SqlParameterParser() {}

  record ParsedSql(String jdbcSql, List<String> parameterNames) {}

  static ParsedSql parse(String sql) {
    StringBuilder out = new StringBuilder(sql.length());
    List<String> names = new ArrayList<>();
    boolean inSingle = false;
    boolean inDouble = false;
    for (int i = 0; i < sql.length(); i++) {
      char ch = sql.charAt(i);
      if (ch == '\'' && !inDouble) {
        inSingle = !inSingle;
        out.append(ch);
        continue;
      }
      if (ch == '"' && !inSingle) {
        inDouble = !inDouble;
        out.append(ch);
        continue;
      }
      if (ch == ':'
          && !inSingle
          && !inDouble
          && i + 1 < sql.length()
          && isNameStart(sql.charAt(i + 1))) {
        if (i > 0 && sql.charAt(i - 1) == ':') {
          out.append(ch);
          continue;
        }
        int end = i + 2;
        while (end < sql.length() && isNamePart(sql.charAt(end))) {
          end++;
        }
        names.add(sql.substring(i + 1, end));
        out.append('?');
        i = end - 1;
        continue;
      }
      out.append(ch);
    }
    return new ParsedSql(out.toString(), names);
  }

  private static boolean isNameStart(char ch) {
    return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || ch == '_';
  }

  private static boolean isNamePart(char ch) {
    return isNameStart(ch) || (ch >= '0' && ch <= '9');
  }
}
