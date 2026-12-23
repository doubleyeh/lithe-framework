package io.lithe.data.jdbc;

import java.util.ArrayList;
import java.util.List;

final class NamedSqlParser {

  private NamedSqlParser() {}

  record ParsedSql(String sql, List<String> names) {}

  static ParsedSql parse(String sql) {
    StringBuilder out = new StringBuilder(sql.length());
    List<String> names = new ArrayList<>();
    int state =
        0; // 0 normal, 1 single quote, 2 double quote, 3 backtick, 4 line comment, 5 block comment
    for (int i = 0; i < sql.length(); i++) {
      char c = sql.charAt(i);
      char next = i + 1 < sql.length() ? sql.charAt(i + 1) : '\0';
      switch (state) {
        case 0 -> {
          if (c == '\'') {
            state = 1;
            out.append(c);
          } else if (c == '"') {
            state = 2;
            out.append(c);
          } else if (c == '`') {
            state = 3;
            out.append(c);
          } else if (c == '#'
              || (c == '-'
                  && next == '-'
                  && (i + 2 >= sql.length() || Character.isWhitespace(sql.charAt(i + 2))))) {
            state = 4;
            out.append(c);
          } else if (c == '/' && next == '*') {
            state = 5;
            out.append(c).append('*');
            i++;
          } else if (c == ':') {
            if (next == ':') {
              out.append("::");
              i++;
            } else if (i + 1 < sql.length() && isStart(next)) {
              int end = i + 2;
              while (end < sql.length() && isPart(sql.charAt(end))) end++;
              names.add(sql.substring(i + 1, end));
              out.append('?');
              i = end - 1;
            } else {
              out.append(c);
            }
          } else {
            out.append(c);
          }
        }
        case 1, 2, 3 -> {
          out.append(c);
          char quote = state == 1 ? '\'' : state == 2 ? '"' : '`';
          if (c == '\\' && state != 3 && i + 1 < sql.length()) {
            out.append(sql.charAt(i + 1));
            i++;
          } else if (c == quote) {
            if (next == quote) {
              out.append(next);
              i++;
            } else {
              state = 0;
            }
          }
        }
        case 4 -> {
          out.append(c);
          if (c == '\n') state = 0;
        }
        case 5 -> {
          out.append(c);
          if (c == '*' && next == '/') {
            out.append('/');
            i++;
            state = 0;
          }
        }
        default -> throw new IllegalStateException();
      }
    }
    return new ParsedSql(out.toString(), names);
  }

  private static boolean isStart(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
  }

  private static boolean isPart(char c) {
    return isStart(c) || (c >= '0' && c <= '9');
  }
}
