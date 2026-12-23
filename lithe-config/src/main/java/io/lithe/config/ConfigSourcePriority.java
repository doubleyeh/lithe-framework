package io.lithe.config;

/** Fixed precedence levels for built-in configuration sources (higher wins). */
public enum ConfigSourcePriority {
  DEFAULTS(0),
  FILE(100),
  ENVIRONMENT(200),
  SYSTEM_PROPERTIES(300),
  PROGRAMMATIC(400);

  private final int value;

  ConfigSourcePriority(int value) {
    this.value = value;
  }

  public int value() {
    return value;
  }
}
