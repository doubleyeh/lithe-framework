package io.lithe.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class NovaExceptionTest {

  @Test
  void preservesMessageAndCause() {
    IllegalStateException root = new IllegalStateException("root");
    NovaException exception = new NovaException("boom", root);

    assertEquals("boom", exception.getMessage());
    assertSame(root, exception.getCause());
  }

  @Test
  void exposesStableErrorCodes() {
    assertEquals("NOT_FOUND", NovaErrorCode.NOT_FOUND.code());
    assertEquals("PAYLOAD_TOO_LARGE", NovaErrorCode.PAYLOAD_TOO_LARGE.code());
    assertEquals("TOO_MANY_REQUESTS", NovaErrorCode.TOO_MANY_REQUESTS.code());
    assertEquals("REQUEST_TIMEOUT", NovaErrorCode.REQUEST_TIMEOUT.code());
    assertEquals(7, NovaErrorCode.values().length);
  }
}
