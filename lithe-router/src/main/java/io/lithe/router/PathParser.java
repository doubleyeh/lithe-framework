package io.lithe.router;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

final class PathParser {

  private PathParser() {}

  /** Splits a path into raw segments; "/" has zero segments. */
  static String[] split(String path) {
    if ("/".equals(path)) {
      return new String[0];
    }
    return path.substring(1).split("/", -1);
  }

  /**
   * Validates raw path syntax and encoding and returns decoded path segments.
   *
   * @throws LitheRouterException with INVALID_PATH on any violation
   */
  static ParsedPath parseAndValidate(String rawPath, boolean pattern) {
    if (!rawPath.startsWith("/")) {
      throw invalidPath(rawPath, "path must start with '/'");
    }
    String[] rawSegments = split(rawPath);
    String[] decodedSegments = new String[rawSegments.length];
    for (int i = 0; i < rawSegments.length; i++) {
      String raw = rawSegments[i];
      if (pattern && raw.isEmpty()) {
        throw invalidPath(rawPath, "empty path segment is not allowed");
      }
      decodedSegments[i] = decodeSegment(rawPath, raw);
    }
    return new ParsedPath(rawSegments, decodedSegments);
  }

  private static String decodeSegment(String fullPath, String segment) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream(segment.length());
    for (int i = 0; i < segment.length(); i++) {
      char ch = segment.charAt(i);
      if (ch == '%') {
        if (i + 2 >= segment.length()) {
          throw invalidPath(fullPath, "incomplete percent encoding");
        }
        int hi = hex(segment.charAt(i + 1));
        int lo = hex(segment.charAt(i + 2));
        if (hi < 0 || lo < 0) {
          throw invalidPath(fullPath, "invalid percent encoding");
        }
        int value = (hi << 4) | lo;
        if (value == '/') {
          throw invalidPath(fullPath, "encoded slash is not allowed");
        }
        if (value == 0) {
          throw invalidPath(fullPath, "encoded null byte is not allowed");
        }
        bytes.write(value);
        i += 2;
      } else {
        if (ch < 0x20 || ch == 0x7f) {
          throw invalidPath(fullPath, "control character is not allowed in path");
        }
        byte[] encoded = String.valueOf(ch).getBytes(StandardCharsets.UTF_8);
        bytes.write(encoded, 0, encoded.length);
      }
    }
    byte[] decodedBytes = bytes.toByteArray();
    String decoded;
    try {
      decoded =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(decodedBytes))
              .toString();
    } catch (CharacterCodingException ex) {
      throw invalidPath(fullPath, "invalid UTF-8 encoding");
    }
    for (int i = 0; i < decoded.length(); i++) {
      char ch = decoded.charAt(i);
      if (ch < 0x20 || ch == 0x7f) {
        throw invalidPath(fullPath, "control character is not allowed in decoded path");
      }
    }
    return decoded;
  }

  private static int hex(char ch) {
    if (ch >= '0' && ch <= '9') {
      return ch - '0';
    }
    if (ch >= 'a' && ch <= 'f') {
      return ch - 'a' + 10;
    }
    if (ch >= 'A' && ch <= 'F') {
      return ch - 'A' + 10;
    }
    return -1;
  }

  private static LitheRouterException invalidPath(String rawPath, String reason) {
    return new LitheRouterException(
        LitheRouterException.Reason.INVALID_PATH, "invalid path '" + rawPath + "': " + reason);
  }

  record ParsedPath(String[] rawSegments, String[] decodedSegments) {}
}
