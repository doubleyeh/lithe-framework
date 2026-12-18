package io.nova.observability.logging;

/** Logger factory SPI. */
@FunctionalInterface
public interface NovaLoggerFactory {
  NovaLogger getLogger(String name);
}
