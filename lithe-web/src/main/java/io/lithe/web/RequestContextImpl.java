package io.lithe.web;

import io.lithe.common.HttpMethod;
import io.lithe.http.HttpRequest;
import io.lithe.http.LitheHttpException;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import io.lithe.router.PathParams;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;

final class RequestContextImpl implements RequestContext {

  private final HttpRequest request;
  private PathParams pathParams;
  private final JsonCodec codec;
  private final Map<String, List<String>> queryParams;
  private boolean bodyRead;
  private List<io.lithe.http.HttpPart> parsedParts;

  RequestContextImpl(HttpRequest request, PathParams pathParams, JsonCodec codec) {
    this.request = request;
    this.pathParams = pathParams;
    this.codec = codec;
    this.queryParams = QueryParser.parse(request.rawQuery());
  }

  @Override
  public HttpMethod method() {
    return request.method();
  }

  @Override
  public String path() {
    return request.rawPath();
  }

  void setPathParams(PathParams pathParams) {
    this.pathParams = pathParams;
  }

  @Override
  public PathParams pathParams() {
    return pathParams;
  }

  @Override
  public String pathParam(String name) {
    return pathParams.get(name);
  }

  @Override
  public String queryParam(String name) {
    List<String> values = queryParams.get(name);
    return values == null || values.isEmpty() ? null : values.get(0);
  }

  @Override
  public List<String> queryParams(String name) {
    List<String> values = queryParams.get(name);
    return values == null ? List.of() : values;
  }

  @Override
  public String header(String name) {
    return request.headers().first(name);
  }

  @Override
  public List<String> headers(String name) {
    return request.headers().get(name);
  }

  @Override
  public long contentLength() {
    return request.contentLength();
  }

  @Override
  public byte[] body() {
    if (bodyRead) {
      throw new IllegalStateException("request body can only be read once");
    }
    bodyRead = true;
    try {
      return request.body().readAllBytes();
    } catch (LitheHttpException ex) {
      throw ex;
    } catch (IOException ex) {
      throw new LitheHttpException(
          LitheHttpException.Reason.BODY_READ_FAILED, "failed to read request body", ex);
    }
  }

  @Override
  public List<io.lithe.http.HttpPart> parts() {
    if (parsedParts == null) {
      parsedParts = MultipartParser.parse(header("Content-Type"), body());
    }
    return parsedParts;
  }

  @Override
  public <T> T jsonBody(Type type) throws LitheJsonException {
    return codec.decode(body(), type);
  }

  @Override
  public String remoteAddress() {
    return request.remoteAddress();
  }
}
