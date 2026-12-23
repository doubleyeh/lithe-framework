package io.lithe.observability.logging;

import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional SLF4J-backed {@link NovaLoggerFactory}.
 *
 * <p>Requires {@code org.slf4j:slf4j-api} on the classpath at runtime; the dependency is optional
 * in nova-observability so applications that do not use SLF4J keep zero logging dependencies.
 */
public final class Slf4jLoggerFactory implements NovaLoggerFactory {

  public static final Slf4jLoggerFactory INSTANCE = new Slf4jLoggerFactory();

  public Slf4jLoggerFactory() {}

  @Override
  public NovaLogger getLogger(String name) {
    Objects.requireNonNull(name, "name");
    return new Slf4jNovaLogger(LoggerFactory.getLogger(name));
  }

  private static final class Slf4jNovaLogger implements NovaLogger {
    private final Logger logger;

    private Slf4jNovaLogger(Logger logger) {
      this.logger = logger;
    }

    @Override
    public void debug(String message) {
      logger.debug(message);
    }

    @Override
    public void debug(String message, Throwable cause) {
      logger.debug(message, cause);
    }

    @Override
    public void info(String message) {
      logger.info(message);
    }

    @Override
    public void info(String message, Throwable cause) {
      logger.info(message, cause);
    }

    @Override
    public void warn(String message) {
      logger.warn(message);
    }

    @Override
    public void warn(String message, Throwable cause) {
      logger.warn(message, cause);
    }

    @Override
    public void error(String message) {
      logger.error(message);
    }

    @Override
    public void error(String message, Throwable cause) {
      logger.error(message, cause);
    }
  }
}
