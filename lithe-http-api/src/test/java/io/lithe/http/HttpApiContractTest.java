package io.lithe.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class HttpApiContractTest {

  @Test
  void configHasDocumentedDefaults() {
    HttpServerConfig config = HttpServerConfig.builder().build();
    assertEquals("0.0.0.0", config.host());
    assertEquals(8080, config.port());
    assertEquals(1024L * 1024L, config.maxRequestBodySize());
    assertEquals(Duration.ofSeconds(30), config.shutdownTimeout());
  }

  @Test
  void configRejectsInvalidValues() {
    assertThrows(IllegalArgumentException.class, () -> HttpServerConfig.builder().port(-1).build());
    assertThrows(
        IllegalArgumentException.class, () -> HttpServerConfig.builder().port(65536).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> HttpServerConfig.builder().maxRequestBodySize(0).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> HttpServerConfig.builder().shutdownTimeout(Duration.ZERO).build());
    assertThrows(
        IllegalArgumentException.class, () -> HttpServerConfig.builder().host(" ").build());
  }

  @Test
  void headerSnapshotIsImmutable() {
    Header header = new Header("X-Test", List.of("one", "two"));
    assertEquals("X-Test", header.name());
    assertEquals(List.of("one", "two"), header.values());
    assertThrows(UnsupportedOperationException.class, () -> header.values().add("three"));
  }
}
