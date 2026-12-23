package io.lithe.web;

import io.lithe.common.HttpMethod;
import io.lithe.common.LitheErrorCode;
import io.lithe.http.HttpHandler;
import io.lithe.http.HttpRequest;
import io.lithe.http.HttpResponse;
import io.lithe.http.LitheHttpException;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import io.lithe.router.LitheRouterException;
import io.lithe.router.MatchResult;
import io.lithe.router.Router;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Web execution pipeline bridging HTTP requests to Router, Middleware, Handler and error handling.
 */
public final class WebApplication implements HttpHandler {

  private static final HttpMethod[] ALLOW_ORDER = {
    HttpMethod.GET,
    HttpMethod.HEAD,
    HttpMethod.POST,
    HttpMethod.PUT,
    HttpMethod.PATCH,
    HttpMethod.DELETE,
    HttpMethod.OPTIONS
  };

  private final Router router;
  private final Map<String, Handler> handlers;
  private final List<Middleware> middlewares;
  private final ExceptionResolver exceptionResolver;
  private final JsonCodec codec;
  private final long maxRequestBodySize;

  private WebApplication(Builder builder) {
    this.router = builder.router;
    this.handlers = Map.copyOf(builder.handlers);
    this.middlewares = List.copyOf(builder.middlewares);
    this.exceptionResolver = new ExceptionResolver(List.copyOf(builder.exceptionHandlers));
    this.codec = builder.codec;
    this.maxRequestBodySize = builder.maxRequestBodySize;
  }

  public static Builder builder() {
    return new Builder();
  }

  @Override
  public void handle(HttpRequest request, HttpResponse response) {
    ResponseContextImpl responseContext = new ResponseContextImpl(response, codec);
    if (request.contentLength() > maxRequestBodySize) {
      writeError(responseContext, 413, LitheErrorCode.PAYLOAD_TOO_LARGE, "Payload too large");
      return;
    }
    RequestContextImpl requestContext;
    try {
      requestContext = new RequestContextImpl(request, EmptyPathParams.INSTANCE, codec);
    } catch (LitheWebException ex) {
      writeError(responseContext, 400, LitheErrorCode.BAD_REQUEST, "Bad request");
      return;
    }
    try {
      invokeChain(
          0,
          requestContext,
          responseContext,
          (req, res) -> dispatch(requestContext, responseContext));
    } catch (Throwable failure) {
      handleException(failure, requestContext, responseContext);
    }
  }

  private void dispatch(RequestContextImpl request, ResponseContextImpl response) throws Exception {
    MatchResult match = router.match(request.method(), request.path());
    switch (match.kind()) {
      case NOT_FOUND -> writeError(response, 404, LitheErrorCode.NOT_FOUND, "Resource not found");
      case METHOD_NOT_ALLOWED -> handleMethodNotAllowed(request.method(), match, response);
      case MATCHED -> {
        Handler handler = handlers.get(match.routeId());
        if (handler == null) {
          writeError(response, 500, LitheErrorCode.INTERNAL_ERROR, "Internal server error");
          return;
        }
        request.setPathParams(match.pathParams());
        handler.handle(request, response);
      }
    }
  }

  private void handleMethodNotAllowed(
      HttpMethod method, MatchResult match, ResponseContextImpl response) {
    String allow = formatAllow(match.allowedMethods());
    if (method == HttpMethod.OPTIONS) {
      response.status(204);
      response.header("Allow", allow);
      response.commitEmpty();
      return;
    }
    response.header("Allow", allow);
    writeError(response, 405, LitheErrorCode.METHOD_NOT_ALLOWED, "Method not allowed");
  }

  private void invokeChain(
      int index, RequestContextImpl request, ResponseContextImpl response, Handler handler)
      throws Exception {
    if (index == middlewares.size()) {
      handler.handle(request, response);
      return;
    }
    Middleware middleware = middlewares.get(index);
    Next next =
        new Next() {
          private boolean called;

          @Override
          public void run() throws Exception {
            if (called) {
              throw new LitheWebException(
                  LitheWebException.Reason.NEXT_ALREADY_CALLED, "next may only be called once");
            }
            called = true;
            invokeChain(index + 1, request, response, handler);
          }
        };
    middleware.apply(request, response, next);
  }

  private void handleException(
      Throwable failure, RequestContext request, ResponseContextImpl response) {
    if (response.isCommitted()) {
      response.abort();
      return;
    }
    ExceptionHandler custom = request == null ? null : exceptionResolver.resolve(failure);
    if (custom != null) {
      try {
        custom.handle(failure, request, response);
      } catch (Throwable handlerFailure) {
        if (response.isCommitted()) {
          response.abort();
        } else {
          writeError(response, 500, LitheErrorCode.INTERNAL_ERROR, "Internal server error");
        }
      }
      return;
    }
    ErrorMapping mapping = mapException(failure);
    writeError(response, mapping.status(), mapping.code(), mapping.message());
  }

  private static ErrorMapping mapException(Throwable failure) {
    if (failure instanceof LitheRouterException router
        && router.reason() == LitheRouterException.Reason.INVALID_PATH) {
      return new ErrorMapping(400, LitheErrorCode.BAD_REQUEST, "Bad request");
    }
    if (failure instanceof LitheHttpException http) {
      return switch (http.reason()) {
        case PAYLOAD_TOO_LARGE ->
            new ErrorMapping(413, LitheErrorCode.PAYLOAD_TOO_LARGE, "Payload too large");
        case BODY_READ_FAILED -> new ErrorMapping(400, LitheErrorCode.BAD_REQUEST, "Bad request");
        default -> new ErrorMapping(500, LitheErrorCode.INTERNAL_ERROR, "Internal server error");
      };
    }
    if (failure instanceof LitheJsonException json) {
      return switch (json.reason()) {
        case INPUT_TOO_LARGE ->
            new ErrorMapping(413, LitheErrorCode.PAYLOAD_TOO_LARGE, "Payload too large");
        case MALFORMED_JSON, TYPE_MISMATCH, UNSUPPORTED_TYPE ->
            new ErrorMapping(400, LitheErrorCode.BAD_REQUEST, "Bad request");
        case ENCODE_FAILED ->
            new ErrorMapping(500, LitheErrorCode.INTERNAL_ERROR, "Internal server error");
      };
    }
    if (failure instanceof LitheWebException web) {
      return switch (web.reason()) {
        case INVALID_QUERY, INVALID_BODY, INVALID_PARAMETER ->
            new ErrorMapping(400, LitheErrorCode.BAD_REQUEST, "Bad request");
        case TOO_MANY_REQUESTS ->
            new ErrorMapping(429, LitheErrorCode.TOO_MANY_REQUESTS, "Too many requests");
        case REQUEST_TIMEOUT ->
            new ErrorMapping(504, LitheErrorCode.REQUEST_TIMEOUT, "Request timeout");
        default -> new ErrorMapping(500, LitheErrorCode.INTERNAL_ERROR, "Internal server error");
      };
    }
    return new ErrorMapping(500, LitheErrorCode.INTERNAL_ERROR, "Internal server error");
  }

  private void writeError(
      ResponseContextImpl response, int status, LitheErrorCode code, String message) {
    if (response.isCommitted()) {
      response.abort();
      return;
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", status);
    body.put("code", code.code());
    body.put("message", message);
    try {
      response.json(status, body);
    } catch (LitheJsonException ex) {
      response.abort();
    }
  }

  private static String formatAllow(Set<HttpMethod> allowed) {
    List<String> tokens = new ArrayList<>();
    for (HttpMethod method : ALLOW_ORDER) {
      if (allowed.contains(method)) {
        tokens.add(method.value());
      }
    }
    return String.join(", ", tokens);
  }

  private record ErrorMapping(int status, LitheErrorCode code, String message) {}

  /** Builder for {@link WebApplication}. */
  public static final class Builder {
    private Router router;
    private final Map<String, Handler> handlers = new LinkedHashMap<>();
    private final List<Middleware> middlewares = new ArrayList<>();
    private final List<ExceptionResolver.Registration> exceptionHandlers = new ArrayList<>();
    private JsonCodec codec;
    private long maxRequestBodySize = 1024L * 1024L;

    private Builder() {}

    public Builder router(Router router) {
      this.router = Objects.requireNonNull(router, "router");
      return this;
    }

    public Builder handler(String routeId, Handler handler) {
      Objects.requireNonNull(routeId, "routeId");
      Objects.requireNonNull(handler, "handler");
      if (routeId.isEmpty()) {
        throw new IllegalArgumentException("routeId must not be empty");
      }
      if (handlers.put(routeId, handler) != null) {
        throw new IllegalArgumentException("duplicate handler routeId: " + routeId);
      }
      return this;
    }

    public Builder middleware(Middleware middleware) {
      middlewares.add(Objects.requireNonNull(middleware, "middleware"));
      return this;
    }

    public Builder exceptionHandler(Class<? extends Throwable> type, ExceptionHandler handler) {
      exceptionHandlers.add(
          ExceptionResolver.registration(type, handler, exceptionHandlers.size()));
      return this;
    }

    public Builder jsonCodec(JsonCodec codec) {
      this.codec = Objects.requireNonNull(codec, "codec");
      return this;
    }

    public Builder maxRequestBodySize(long maxRequestBodySize) {
      this.maxRequestBodySize = maxRequestBodySize;
      return this;
    }

    public WebApplication build() {
      Objects.requireNonNull(router, "router");
      Objects.requireNonNull(codec, "codec");
      if (maxRequestBodySize <= 0) {
        throw new IllegalArgumentException("maxRequestBodySize must be greater than 0");
      }
      return new WebApplication(this);
    }
  }
}
