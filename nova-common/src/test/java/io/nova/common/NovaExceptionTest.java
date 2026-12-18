package io.nova.common;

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
    assertEquals(5, NovaErrorCode.values().length);
  }
}
