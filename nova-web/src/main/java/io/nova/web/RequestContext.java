package io.nova.web;

import io.nova.common.HttpMethod;
import io.nova.json.NovaJsonException;
import io.nova.json.TypeRef;
import io.nova.router.PathParams;
import java.lang.reflect.Type;
import java.util.List;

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

  long contentLength();

  /**
   * Reads the request body once. Second call throws {@link IllegalStateException}.
   *
   * @return body bytes
   */
  byte[] body();

  /** Parses multipart/form-data parts; empty list when the request is not multipart. */
  default java.util.List<io.nova.http.HttpPart> parts() {
    return java.util.List.of();
  }

  /** Returns the first multipart part with the given name, or null. */
  default io.nova.http.HttpPart part(String name) {
    for (io.nova.http.HttpPart part : parts()) {
      if (part.name().equals(name)) {
        return part;
      }
    }
    return null;
  }

  /** Reads body and decodes JSON using the configured codec. */
  <T> T jsonBody(Type type) throws NovaJsonException;

  /** Convenience overload using a captured type reference. */
  default <T> T jsonBody(TypeRef<T> type) throws NovaJsonException {
    return jsonBody(type.type());
  }

  String remoteAddress();
}
