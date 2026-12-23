package io.lithe.web;

import io.lithe.http.HttpPart;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Minimal RFC 7578 parser; maps bytes through ISO-8859-1 so binary content is preserved. */
final class MultipartParser {

  private MultipartParser() {}

  static List<HttpPart> parse(String contentType, byte[] body) {
    if (contentType == null || !contentType.toLowerCase().startsWith("multipart/form-data")) {
      return List.of();
    }
    String boundary = boundary(contentType);
    if (boundary == null) {
      throw new LitheWebException(
          LitheWebException.Reason.INVALID_PARAMETER, "multipart boundary is missing");
    }
    String raw = new String(body, StandardCharsets.ISO_8859_1);
    String delimiter = "--" + boundary;
    List<HttpPart> parts = new ArrayList<>();
    int position = raw.indexOf(delimiter);
    while (position >= 0) {
      int headerStart = position + delimiter.length();
      if (raw.startsWith("--", headerStart)) {
        break;
      }
      if (raw.startsWith("\r\n", headerStart)) {
        headerStart += 2;
      } else if (headerStart < raw.length() && raw.charAt(headerStart) == '\n') {
        headerStart += 1;
      }
      int headerEnd = raw.indexOf("\r\n\r\n", headerStart);
      int lineFeedEnd = headerEnd < 0 ? raw.indexOf("\n\n", headerStart) : -1;
      if (headerEnd < 0 && lineFeedEnd < 0) {
        break;
      }
      boolean crlf = headerEnd >= 0;
      int contentStart = (crlf ? headerEnd : lineFeedEnd) + (crlf ? 4 : 2);
      String headers = raw.substring(headerStart, crlf ? headerEnd : lineFeedEnd).replace("\r", "");
      int next = raw.indexOf(delimiter, contentStart);
      if (next < 0) {
        break;
      }
      int contentEnd = next;
      if (contentEnd > contentStart && raw.charAt(contentEnd - 1) == '\n') {
        contentEnd--;
      }
      if (contentEnd > contentStart && raw.charAt(contentEnd - 1) == '\r') {
        contentEnd--;
      }
      String content = raw.substring(contentStart, contentEnd);
      parts.add(toPart(headers, content.getBytes(StandardCharsets.ISO_8859_1)));
      position = next;
    }
    return List.copyOf(parts);
  }

  private static HttpPart toPart(String headers, byte[] bytes) {
    String name = null;
    String filename = null;
    String contentType = null;
    for (String line : headers.split("\n")) {
      String lower = line.toLowerCase();
      if (lower.startsWith("content-disposition:")) {
        name = attribute(line, "name=");
        filename = attribute(line, "filename=");
      } else if (lower.startsWith("content-type:")) {
        contentType = line.substring(line.indexOf(':') + 1).trim();
      }
    }
    if (name == null) {
      throw new LitheWebException(
          LitheWebException.Reason.INVALID_PARAMETER, "multipart part has no name");
    }
    final String partName = name;
    final String partFilename = filename;
    final String partContentType = contentType == null ? "application/octet-stream" : contentType;
    return new HttpPart() {
      @Override
      public String name() {
        return partName;
      }

      @Override
      public String filename() {
        return partFilename;
      }

      @Override
      public String contentType() {
        return partContentType;
      }

      @Override
      public byte[] bytes() {
        return bytes;
      }
    };
  }

  private static String attribute(String line, String key) {
    int index = -1;
    int from = 0;
    while (true) {
      int found = line.indexOf(key, from);
      if (found < 0) {
        return null;
      }
      if (found == 0 || line.charAt(found - 1) == ';' || line.charAt(found - 1) == ' ') {
        index = found;
        break;
      }
      from = found + 1;
    }
    int start = index + key.length();
    if (start >= line.length() || line.charAt(start) != '"') {
      int end = start;
      while (end < line.length()
          && line.charAt(end) != ';'
          && line.charAt(end) != '\r'
          && line.charAt(end) != '\n') {
        end++;
      }
      return line.substring(start, end).trim();
    }
    int end = line.indexOf('"', start + 1);
    return end < 0 ? null : line.substring(start + 1, end);
  }

  private static String boundary(String contentType) {
    String[] segments = contentType.split(";");
    for (String segment : segments) {
      String trimmed = segment.trim();
      if (trimmed.toLowerCase().startsWith("boundary=")) {
        String value = trimmed.substring("boundary=".length()).trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
          return value.substring(1, value.length() - 1);
        }
        return value;
      }
    }
    return null;
  }
}
