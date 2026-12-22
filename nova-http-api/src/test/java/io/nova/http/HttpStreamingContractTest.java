package io.nova.http;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class HttpStreamingContractTest {

  private static final HttpResponse BUFFERED_RESPONSE =
      new HttpResponse() {
        @Override
        public void setStatus(int statusCode) {}

        @Override
        public int status() {
          return 200;
        }

        @Override
        public void setHeader(String name, String value) {}

        @Override
        public void addHeader(String name, String value) {}

        @Override
        public void write(byte[] data) {}

        @Override
        public void commit() {}

        @Override
        public boolean isCommitted() {
          return false;
        }

        @Override
        public void abort() {}
      };

  @Test
  void streamingDefaultsPreserveBackwardCompatibility() {
    assertThrows(
        UnsupportedOperationException.class, () -> BUFFERED_RESPONSE.startStreaming("text/plain"));
    assertThrows(
        UnsupportedOperationException.class,
        () -> BUFFERED_RESPONSE.writeChunk(new byte[] {1}));
    assertDoesNotThrow(BUFFERED_RESPONSE::finishStreaming);
  }
}
