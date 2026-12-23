package io.lithe.web;

import io.lithe.http.HttpResponse;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

final class ResponseContextImpl implements ResponseContext {

  private final HttpResponse response;
  private final JsonCodec codec;
  private boolean contentTypeSet;

  ResponseContextImpl(HttpResponse response, JsonCodec codec) {
    this.response = response;
    this.codec = codec;
  }

  @Override
  public void status(int status) {
    response.setStatus(status);
  }

  @Override
  public int status() {
    return response.status();
  }

  @Override
  public void header(String name, String value) {
    Objects.requireNonNull(name, "name");
    response.setHeader(name, value);
    if (name.equalsIgnoreCase("Content-Type")) {
      contentTypeSet = true;
    }
  }

  @Override
  public void addHeader(String name, String value) {
    Objects.requireNonNull(name, "name");
    response.addHeader(name, value);
    if (name.equalsIgnoreCase("Content-Type")) {
      contentTypeSet = true;
    }
  }

  @Override
  public void text(String text) {
    Objects.requireNonNull(text, "text");
    if (!contentTypeSet) {
      header("Content-Type", "text/plain; charset=UTF-8");
    }
    response.write(text.getBytes(StandardCharsets.UTF_8));
  }

  @Override
  public void json(Object value) throws LitheJsonException {
    byte[] encoded = codec.encode(value);
    if (!contentTypeSet) {
      header("Content-Type", "application/json");
    }
    response.write(encoded);
  }

  @Override
  public void json(int status, Object value) throws LitheJsonException {
    byte[] encoded = codec.encode(value);
    response.setStatus(status);
    if (!contentTypeSet) {
      header("Content-Type", "application/json");
    }
    response.write(encoded);
  }

  @Override
  public void bytes(byte[] data) {
    Objects.requireNonNull(data, "data");
    response.write(data);
  }

  @Override
  public StreamingResponse stream(String contentType) {
    response.startStreaming(contentType);
    return new StreamingResponseImpl(response, codec);
  }

  @Override
  public boolean isCommitted() {
    return response.isCommitted();
  }

  @Override
  public void abort() {
    response.abort();
  }

  void commitEmpty() {
    response.commit();
  }
}
