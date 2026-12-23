package io.lithe.web;

import io.lithe.common.HttpMethod;
import io.lithe.json.LitheJsonException;
import io.lithe.json.TypeRef;
import io.lithe.router.PathParams;
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Per-request read context, valid only during the current handler execution. */
public interface RequestContext {

  HttpMethod method();

  /** Raw request path without query. */
  String path();

  PathParams pathParams();

  /** Returns decoded path parameter or null when absent. */
  String pathParam(String name);

  /** Returns first decoded query parameter value or null when absent. */
  String queryParam(String name);

  /** Returns all decoded query values in request order; empty when absent. */
  List<String> queryParams(String name);

  /** Returns first header value or null when absent; case-insensitive name. */
  String header(String name);

  List<String> headers(String name);

  /** Returns the first cookie value with the given name, or null when absent. */
  default String cookie(String name) {
    Objects.requireNonNull(name, "name");
    return cookies().get(name);
  }

  /** Parses all Cookie header values; the first occurrence of a name wins. */
  default Map<String, String> cookies() {
    Map<String, String> result = new LinkedHashMap<>();
    for (String header : headers("Cookie")) {
      if (header == null || header.isEmpty()) {
        continue;
      }
      for (String segment : header.split(";")) {
        int equals = segment.indexOf('=');
        if (equals <= 0) {
          continue;
        }
        String name = segment.substring(0, equals).trim();
        if (name.isEmpty() || result.containsKey(name)) {
          continue;
        }
        String value = segment.substring(equals + 1).trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
          value = value.substring(1, value.length() - 1);
        }
        result.put(name, value);
      }
    }
    return Collections.unmodifiableMap(result);
  }

  long contentLength();

  /**
   * Reads the request body once. Second call throws {@link IllegalStateException}.
   *
   * @return body bytes
   */
  byte[] body();

  /** Parses multipart/form-data parts; empty list when the request is not multipart. */
  default java.util.List<io.lithe.http.HttpPart> parts() {
    return java.util.List.of();
  }

  /** Returns the first multipart part with the given name, or null. */
  default io.lithe.http.HttpPart part(String name) {
    for (io.lithe.http.HttpPart part : parts()) {
      if (part.name().equals(name)) {
        return part;
      }
    }
    return null;
  }

  /** Reads body and decodes JSON using the configured codec. */
  <T> T jsonBody(Type type) throws LitheJsonException;

  /** Convenience overload using a captured type reference. */
  default <T> T jsonBody(TypeRef<T> type) throws LitheJsonException {
    return jsonBody(type.type());
  }

  String remoteAddress();
}
