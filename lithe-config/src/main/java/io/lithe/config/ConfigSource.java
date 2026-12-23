package io.lithe.config;

import java.util.Optional;

/** Immutable configuration value source. Higher priority overrides lower priority sources. */
public interface ConfigSource {

  String name();

  int priority();

  /** Looks up a configuration key; returns empty when the source does not contain it. */
  Optional<String> get(String key);
}
