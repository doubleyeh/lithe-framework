package io.lithe.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class HttpMethodTest {

  @Test
  void exposesCanonicalTokens() {
    assertEquals("GET", HttpMethod.GET.value());
    assertEquals("PATCH", HttpMethod.PATCH.value());
    assertEquals(7, HttpMethod.values().length);
  }

  @Test
  void parsesExactUppercaseTokens() {
    assertEquals(Optional.of(HttpMethod.POST), HttpMethod.tryParse("POST"));
    assertEquals(Optional.of(HttpMethod.OPTIONS), HttpMethod.tryParse("OPTIONS"));
    assertEquals(Optional.of(HttpMethod.HEAD), HttpMethod.tryParse("HEAD"));
  }

  @Test
  void rejectsNullUnknownAndLowercaseTokens() {
    assertTrue(HttpMethod.tryParse(null).isEmpty());
    assertTrue(HttpMethod.tryParse("get").isEmpty());
    assertTrue(HttpMethod.tryParse("TRACE").isEmpty());
    assertTrue(HttpMethod.tryParse("").isEmpty());
  }
}
