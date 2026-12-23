package io.lithe.observability.logging;

/** No-op logger factory useful for tests and embedded usage. */
public final class NopLoggerFactory implements NovaLoggerFactory {

  public static final NopLoggerFactory INSTANCE = new NopLoggerFactory();

  private static final NovaLogger NOP =
      new NovaLogger() {
        @Override
        public void debug(String message) {}

        @Override
        public void debug(String message, Throwable cause) {}

        @Override
        public void info(String message) {}

        @Override
        public void info(String message, Throwable cause) {}

        @Override
        public void warn(String message) {}

        @Override
        public void warn(String message, Throwable cause) {}

        @Override
        public void error(String message) {}

        @Override
        public void error(String message, Throwable cause) {}
      };

  private NopLoggerFactory() {}

  @Override
  public NovaLogger getLogger(String name) {
    return NOP;
  }
}
