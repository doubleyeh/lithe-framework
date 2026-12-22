package io.nova.demo.support;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** CSV 生成：UTF-8 BOM + CRLF + 公式注入防护，行为与 mini-mall 保持一致。 */
public final class CsvExporter {

  private static final String BOM = "\uFEFF";
  private static final String CRLF = "\r\n";

  private CsvExporter() {}

  public static byte[] toCsv(List<String> headers, List<List<String>> rows) {
    StringBuilder csv = new StringBuilder(BOM);
    csv.append(line(headers));
    for (List<String> row : rows) {
      csv.append(line(row));
    }
    return csv.toString().getBytes(StandardCharsets.UTF_8);
  }

  public static String line(List<String> cells) {
    StringBuilder builder = new StringBuilder();
    for (int i = 0; i < cells.size(); i++) {
      if (i > 0) {
        builder.append(',');
      }
      builder.append(escape(cells.get(i)));
    }
    return builder.append(CRLF).toString();
  }

  private static String escape(String value) {
    if (value == null || value.isEmpty()) {
      return "";
    }
    String safe = neutralizeFormula(value);
    if (safe.indexOf('"') >= 0 || safe.indexOf(',') >= 0
        || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0) {
      return '"' + safe.replace("\"", "\"\"") + '"';
    }
    return safe;
  }

  private static String neutralizeFormula(String value) {
    char first = value.charAt(0);
    if (first == '=' || first == '+' || first == '-' || first == '@') {
      return "'" + value;
    }
    return value;
  }
}
