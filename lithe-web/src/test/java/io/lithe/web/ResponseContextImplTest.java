package io.lithe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.http.HttpResponse;
import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class ResponseContextImplTest {

  private static final class FakeResponse implements HttpResponse {
    private int status = 200;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private boolean committed;
    private boolean aborted;
    private boolean commitCalled;

    @Override
    public void setStatus(int statusCode) {
      if (committed) {
        throw new IllegalStateException("committed");
      }
      status = statusCode;
    }

    @Override
    public int status() {
      return status;
    }

    @Override
    public void setHeader(String name, String value) {
      if (committed) {
        throw new IllegalStateException("committed");
      }
      headers.put(name, value);
    }

    @Override
    public void addHeader(String name, String value) {
      setHeader(name, value);
    }

    @Override
    public void write(byte[] data) {
      if (aborted) {
        throw new IllegalStateException("aborted");
      }
      committed = true;
      body.writeBytes(data);
    }

    @Override
    public void commit() {
      if (committed) {
        throw new IllegalStateException("committed");
      }
      committed = true;
      commitCalled = true;
    }

    private boolean streaming;
    private boolean streamFinished;

    @Override
    public void startStreaming(String contentType) {
      if (aborted) {
        throw new IllegalStateException("aborted");
      }
      if (committed) {
        throw new IllegalStateException("committed");
      }
      if (contentType != null) {
        headers.put("Content-Type", contentType);
      }
      committed = true;
      streaming = true;
    }

    @Override
    public void writeChunk(byte[] data) {
      if (!streaming || streamFinished) {
        throw new IllegalStateException("not streaming");
      }
      body.writeBytes(data);
    }

    @Override
    public void finishStreaming() {
      streaming = false;
      streamFinished = true;
    }

    @Override
    public boolean isCommitted() {
      return committed;
    }

    @Override
    public void abort() {
      aborted = true;
    }
  }

  private static final JsonCodec CODEC =
      new JsonCodec() {
        @Override
        public byte[] encode(Object value) {
          return String.valueOf(value).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public <T> T decode(byte[] data, Type type) throws LitheJsonException {
          throw new UnsupportedOperationException();
        }
      };

  @Test
  void textSetsDefaultContentTypeAndCommits() {
    FakeResponse raw = new FakeResponse();
    ResponseContextImpl context = new ResponseContextImpl(raw, CODEC);
    context.text("hello");
    assertTrue(context.isCommitted());
    assertEquals("text/plain; charset=UTF-8", raw.headers.get("Content-Type"));
    assertEquals("hello", raw.body.toString(StandardCharsets.UTF_8));
    assertThrows(IllegalStateException.class, () -> context.status(201));
    assertThrows(IllegalStateException.class, () -> context.header("X", "y"));
  }

  @Test
  void jsonRespectsExplicitContentTypeAndStatus() throws Exception {
    FakeResponse raw = new FakeResponse();
    ResponseContextImpl context = new ResponseContextImpl(raw, CODEC);
    context.header("Content-Type", "application/problem+json");
    context.json(201, "ok");
    assertEquals(201, raw.status);
    assertEquals("application/problem+json", raw.headers.get("Content-Type"));
    assertEquals("ok", raw.body.toString(StandardCharsets.UTF_8));
  }

  @Test
  void commitEmptyAndAbortDelegate() {
    FakeResponse raw = new FakeResponse();
    ResponseContextImpl context = new ResponseContextImpl(raw, CODEC);
    assertFalse(context.isCommitted());
    context.commitEmpty();
    assertTrue(raw.commitCalled);
    context.abort();
    assertTrue(raw.aborted);
    Objects.requireNonNull(context);
  }

  @Test
  void streamWritesTextAndJsonChunksThenFinishes() throws Exception {
    FakeResponse raw = new FakeResponse();
    ResponseContextImpl context = new ResponseContextImpl(raw, CODEC);
    StreamingResponse stream = context.stream("text/event-stream");
    assertTrue(context.isCommitted());
    assertEquals("text/event-stream", raw.headers.get("Content-Type"));
    stream.text("hello").json(42).flush();
    stream.close();
    stream.close();
    assertEquals("hello42", raw.body.toString(StandardCharsets.UTF_8));
  }
}
