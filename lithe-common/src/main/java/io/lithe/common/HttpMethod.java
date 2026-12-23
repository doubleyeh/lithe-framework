package io.lithe.common;

import java.util.Optional;

/** HTTP methods supported by LITHE Framework in Phase 1. */
public enum HttpMethod {
  GET,
  POST,
  PUT,
  PATCH,
  DELETE,
  OPTIONS,
  HEAD;

  /**
   * Returns the canonical HTTP method token.
   *
   * @return uppercase HTTP method token
   */
  public String value() {
    return name();
  }

  /**
   * Parses an exact uppercase HTTP method token.
   *
   * @param token raw method token; may be null
   * @return matching method, or empty when token is null, lowercase, or unknown
   */
  public static Optional<HttpMethod> tryParse(String token) {
    if (token == null) {
      return Optional.empty();
    }
    return switch (token) {
      case "GET" -> Optional.of(GET);
      case "POST" -> Optional.of(POST);
      case "PUT" -> Optional.of(PUT);
      case "PATCH" -> Optional.of(PATCH);
      case "DELETE" -> Optional.of(DELETE);
      case "OPTIONS" -> Optional.of(OPTIONS);
      case "HEAD" -> Optional.of(HEAD);
      default -> Optional.empty();
    };
  }
}
