package io.lithe.observability;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.lithe.observability.logging.LitheLogger;
import io.lithe.observability.logging.Slf4jLoggerFactory;
import org.junit.jupiter.api.Test;

class Slf4jLoggerFactoryTest {

  @Test
  void bridgesAllLevelsWithoutSlf4jBinding() {
    Slf4jLoggerFactory factory = Slf4jLoggerFactory.INSTANCE;
    LitheLogger logger = factory.getLogger("io.lithe.test.slf4j");
    assertNotNull(logger);
    RuntimeException cause = new RuntimeException("boom");
    assertDoesNotThrow(
        () -> {
          logger.debug("d");
          logger.debug("d", cause);
          logger.info("i");
          logger.info("i", cause);
          logger.warn("w");
          logger.warn("w", cause);
          logger.error("e");
          logger.error("e", cause);
        });
    assertThrows(NullPointerException.class, () -> factory.getLogger(null));
  }
}
