package io.lithe.observability.logging;

/** Logger factory SPI. */
@FunctionalInterface
public interface LitheLoggerFactory {
  LitheLogger getLogger(String name);
}
