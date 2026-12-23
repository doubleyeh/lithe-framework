package io.lithe.observability.logging;

import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/** JDK java.util.logging backed factory with no external logging dependency. */
public final class JdkLoggerFactory implements LitheLoggerFactory {

  public static final JdkLoggerFactory INSTANCE = new JdkLoggerFactory();

  public JdkLoggerFactory() {}

  @Override
  public LitheLogger getLogger(String name) {
    Objects.requireNonNull(name, "name");
    Logger logger = Logger.getLogger(name);
    return new JdkLitheLogger(logger);
  }

  private static final class JdkLitheLogger implements LitheLogger {
    private final Logger logger;

    private JdkLitheLogger(Logger logger) {
      this.logger = logger;
    }

    @Override
    public void debug(String message) {
      logger.log(Level.FINE, message);
    }

    @Override
    public void debug(String message, Throwable cause) {
      logger.log(Level.FINE, message, cause);
    }

    @Override
    public void info(String message) {
      logger.log(Level.INFO, message);
    }

    @Override
    public void info(String message, Throwable cause) {
      logger.log(Level.INFO, message, cause);
    }

    @Override
    public void warn(String message) {
      logger.log(Level.WARNING, message);
    }

    @Override
    public void warn(String message, Throwable cause) {
      logger.log(Level.WARNING, message, cause);
    }

    @Override
    public void error(String message) {
      logger.log(Level.SEVERE, message);
    }

    @Override
    public void error(String message, Throwable cause) {
      logger.log(Level.SEVERE, message, cause);
    }
  }
}
