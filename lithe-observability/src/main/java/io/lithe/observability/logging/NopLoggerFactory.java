package io.lithe.observability.logging;

/** No-op logger factory useful for tests and embedded usage. */
public final class NopLoggerFactory implements LitheLoggerFactory {

  public static final NopLoggerFactory INSTANCE = new NopLoggerFactory();

  private static final LitheLogger NOP =
      new LitheLogger() {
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
  public LitheLogger getLogger(String name) {
    return NOP;
  }
}
