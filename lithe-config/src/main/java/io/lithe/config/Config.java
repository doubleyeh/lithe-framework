package io.lithe.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Immutable resolved configuration view with explicit source precedence. */
public interface Config {

  static Builder builder() {
    return new Builder();
  }

  /** Returns the highest-priority value for a key. */
  Optional<String> get(String key);

  boolean contains(String key);

  String get(String key, String defaultValue);

  String getRequired(String key) throws NovaConfigException;

  int getInt(String key, int defaultValue) throws NovaConfigException;

  int requireInt(String key) throws NovaConfigException;

  long getLong(String key, long defaultValue) throws NovaConfigException;

  long requireLong(String key) throws NovaConfigException;

  double getDouble(String key, double defaultValue) throws NovaConfigException;

  double requireDouble(String key) throws NovaConfigException;

  boolean getBoolean(String key, boolean defaultValue) throws NovaConfigException;

  boolean requireBoolean(String key) throws NovaConfigException;

  Duration getDuration(String key, Duration defaultValue) throws NovaConfigException;

  Duration requireDuration(String key) throws NovaConfigException;

  /** Comma-separated list value with trimming and empty entries removed. */
  List<String> getList(String key, List<String> defaultValue) throws NovaConfigException;

  /** Binds keys using default prefix (empty) to an immutable Java record. */
  <T> T bind(Class<T> recordType) throws NovaConfigException;

  /**
   * Binds keys under {@code prefix} to an immutable Java record; component camelCase names map to
   * kebab-case keys such as {@code server.max-connections}.
   */
  <T> T bind(Class<T> recordType, String prefix) throws NovaConfigException;

  /** Builder assembling immutable configuration sources. */
  final class Builder {
    private final List<ConfigSource> sources = new ArrayList<>();

    private Builder() {}

    public Builder addSource(ConfigSource source) {
      sources.add(java.util.Objects.requireNonNull(source, "source"));
      return this;
    }

    public Builder addSources(ConfigSource... sources) {
      java.util.Objects.requireNonNull(sources, "sources");
      for (ConfigSource source : sources) {
        addSource(source);
      }
      return this;
    }

    public Config build() {
      return new DefaultConfig(sources);
    }
  }
}
