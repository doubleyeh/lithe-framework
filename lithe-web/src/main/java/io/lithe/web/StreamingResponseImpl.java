package io.lithe.web;

import io.lithe.http.HttpResponse;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import java.nio.charset.Charset;
import java.util.Objects;

final class StreamingResponseImpl implements StreamingResponse {

  private final HttpResponse response;
  private final JsonCodec codec;

  StreamingResponseImpl(HttpResponse response, JsonCodec codec) {
    this.response = response;
    this.codec = codec;
  }

  @Override
  public StreamingResponse bytes(byte[] data) {
    Objects.requireNonNull(data, "data");
    response.writeChunk(data);
    return this;
  }

  @Override
  public StreamingResponse text(String text, Charset charset) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(charset, "charset");
    return bytes(text.getBytes(charset));
  }

  @Override
  public StreamingResponse json(Object value) throws LitheJsonException {
    return bytes(codec.encode(value));
  }

  @Override
  public StreamingResponse flush() {
    // Http contract writes each chunk directly; force completion semantics are delegated to close.
    return this;
  }

  @Override
  public void close() {
    response.finishStreaming();
  }
}
