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

  String getRequired(String key) throws LitheConfigException;

  int getInt(String key, int defaultValue) throws LitheConfigException;

  int requireInt(String key) throws LitheConfigException;

  long getLong(String key, long defaultValue) throws LitheConfigException;

  long requireLong(String key) throws LitheConfigException;

  double getDouble(String key, double defaultValue) throws LitheConfigException;

  double requireDouble(String key) throws LitheConfigException;

  boolean getBoolean(String key, boolean defaultValue) throws LitheConfigException;

  boolean requireBoolean(String key) throws LitheConfigException;

  Duration getDuration(String key, Duration defaultValue) throws LitheConfigException;

  Duration requireDuration(String key) throws LitheConfigException;

  /** Comma-separated list value with trimming and empty entries removed. */
  List<String> getList(String key, List<String> defaultValue) throws LitheConfigException;

  /** Binds keys using default prefix (empty) to an immutable Java record. */
  <T> T bind(Class<T> recordType) throws LitheConfigException;

  /**
   * Binds keys under {@code prefix} to an immutable Java record; component camelCase names map to
   * kebab-case keys such as {@code server.max-connections}.
   */
  <T> T bind(Class<T> recordType, String prefix) throws LitheConfigException;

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
