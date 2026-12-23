package io.lithe.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class LitheExceptionTest {

  @Test
  void preservesMessageAndCause() {
    IllegalStateException root = new IllegalStateException("root");
    LitheException exception = new LitheException("boom", root);

    assertEquals("boom", exception.getMessage());
    assertSame(root, exception.getCause());
  }

  @Test
  void exposesStableErrorCodes() {
    assertEquals("NOT_FOUND", LitheErrorCode.NOT_FOUND.code());
    assertEquals("PAYLOAD_TOO_LARGE", LitheErrorCode.PAYLOAD_TOO_LARGE.code());
    assertEquals("TOO_MANY_REQUESTS", LitheErrorCode.TOO_MANY_REQUESTS.code());
    assertEquals("REQUEST_TIMEOUT", LitheErrorCode.REQUEST_TIMEOUT.code());
    assertEquals(7, LitheErrorCode.values().length);
  }
}
