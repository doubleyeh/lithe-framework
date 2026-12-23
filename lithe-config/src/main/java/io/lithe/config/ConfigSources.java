package io.lithe.config;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/** Factory methods for built-in configuration sources with fixed precedence. */
public final class ConfigSources {

  private ConfigSources() {}

  public static ConfigSource defaults(Map<String, String> values) {
    return mapSource("defaults", ConfigSourcePriority.DEFAULTS.value(), values);
  }

  /**
   * Loads a UTF-8 properties resource from the thread context class loader using the standard FILE
   * priority. Missing resources are ignored so applications can omit optional config files.
   */
  public static ConfigSource classpathProperties(String resourceName) {
    return classpathProperties(resourceName, ConfigSourcePriority.FILE.value());
  }

  public static ConfigSource classpathProperties(String resourceName, int priority) {
    Objects.requireNonNull(resourceName, "resourceName");
    ClassLoader loader = Thread.currentThread().getContextClassLoader();
    if (loader == null) {
      loader = ConfigSources.class.getClassLoader();
    }
    Properties properties = new Properties();
    try (Reader reader =
        new java.io.InputStreamReader(
            loader.getResourceAsStream(resourceName), StandardCharsets.UTF_8)) {
      properties.load(reader);
    } catch (IOException ex) {
      throw new LitheConfigException(
          LitheConfigException.Reason.SOURCE_LOAD_FAILED,
          null,
          "failed to load classpath configuration '" + resourceName + "': " + ex.getMessage(),
          ex);
    } catch (NullPointerException ex) {
      return mapSource("classpath:" + resourceName, priority, Map.of());
    }
    Map<String, String> values = new HashMap<>();
    for (String name : properties.stringPropertyNames()) {
      values.put(name, properties.getProperty(name));
    }
    return mapSource("classpath:" + resourceName, priority, values);
  }

  /** Loads a UTF-8 Java properties file. Missing or unreadable files fail explicitly. */
  public static ConfigSource propertiesFile(Path path) {
    return propertiesFile(path, ConfigSourcePriority.FILE.value());
  }

  public static ConfigSource propertiesFile(Path path, int priority) {
    Objects.requireNonNull(path, "path");
    Properties properties = new Properties();
    try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
      properties.load(reader);
    } catch (IOException | IllegalArgumentException ex) {
      throw new LitheConfigException(
          LitheConfigException.Reason.SOURCE_LOAD_FAILED,
          null,
          "failed to load configuration file '" + path + "': " + ex.getMessage(),
          ex);
    }
    Map<String, String> values = new HashMap<>();
    for (String name : properties.stringPropertyNames()) {
      values.put(name, properties.getProperty(name));
    }
    return mapSource("file:" + path, priority, values);
  }

  /** Snapshots the process environment; keys map by upper-casing and replacing '.'/'-' with '_'. */
  public static ConfigSource environment() {
    return environment(System.getenv());
  }

  public static ConfigSource environment(Map<String, String> environment) {
    Objects.requireNonNull(environment, "environment");
    Map<String, String> snapshot = new HashMap<>(environment);
    return new SnapshotSource(
        "environment", ConfigSourcePriority.ENVIRONMENT.value(), snapshot, true);
  }

  public static ConfigSource systemProperties() {
    Properties properties = System.getProperties();
    Map<String, String> values = new HashMap<>();
    for (String name : properties.stringPropertyNames()) {
      String value = properties.getProperty(name);
      if (value != null) {
        values.put(name, value);
      }
    }
    return mapSource("system-properties", ConfigSourcePriority.SYSTEM_PROPERTIES.value(), values);
  }

  public static ConfigSource systemProperties(Map<String, String> values) {
    return mapSource("system-properties", ConfigSourcePriority.SYSTEM_PROPERTIES.value(), values);
  }

  public static ConfigSource programmatic(Map<String, String> values) {
    return mapSource("programmatic", ConfigSourcePriority.PROGRAMMATIC.value(), values);
  }

  public static ConfigSource of(String name, int priority, Map<String, String> values) {
    Objects.requireNonNull(name, "name");
    return mapSource(name, priority, values);
  }

  private static ConfigSource mapSource(String name, int priority, Map<String, String> values) {
    Objects.requireNonNull(values, "values");
    Map<String, String> snapshot = new HashMap<>();
    for (Map.Entry<String, String> entry : values.entrySet()) {
      snapshot.put(
          Objects.requireNonNull(entry.getKey(), "configuration key"),
          Objects.requireNonNull(entry.getValue(), "configuration value"));
    }
    return new SnapshotSource(name, priority, snapshot, false);
  }

  private static final class SnapshotSource implements ConfigSource {
    private final String name;
    private final int priority;
    private final Map<String, String> values;
    private final boolean environmentLookup;

    private SnapshotSource(
        String name, int priority, Map<String, String> values, boolean environmentLookup) {
      this.name = name;
      this.priority = priority;
      this.values = Collections.unmodifiableMap(values);
      this.environmentLookup = environmentLookup;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public int priority() {
      return priority;
    }

    @Override
    public Optional<String> get(String key) {
      Objects.requireNonNull(key, "key");
      if (environmentLookup) {
        return Optional.ofNullable(values.get(toEnvironmentName(key)));
      }
      return Optional.ofNullable(values.get(key));
    }

    private static String toEnvironmentName(String key) {
      return key.replace('.', '_').replace('-', '_').toUpperCase(java.util.Locale.ROOT);
    }
  }
}
