package io.lithe.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class DefaultConfig implements Config {

  private final List<ConfigSource> sources;

  DefaultConfig(List<ConfigSource> sources) {
    List<ConfigSource> sorted = new ArrayList<>(sources);
    sorted.sort(Comparator.comparingInt(ConfigSource::priority).reversed());
    this.sources = List.copyOf(sorted);
  }

  @Override
  public Optional<String> get(String key) {
    Objects.requireNonNull(key, "key");
    for (ConfigSource source : sources) {
      Optional<String> value = source.get(key);
      if (value.isPresent()) {
        return Optional.of(resolve(value.get(), new java.util.HashSet<>()));
      }
    }
    return Optional.empty();
  }

  private String resolve(String value, java.util.Set<String> visiting) {
    int start = value.indexOf("${");
    if (start < 0) {
      return value;
    }
    int end = value.indexOf('}', start + 2);
    if (end < 0) {
      return value;
    }
    String expression = value.substring(start + 2, end);
    String replacement;
    String nestedKey;
    String fallback = null;
    int colon = expression.indexOf(':');
    if (colon >= 0) {
      nestedKey = expression.substring(0, colon);
      fallback = expression.substring(colon + 1);
    } else {
      nestedKey = expression;
    }
    if (!visiting.add(nestedKey)) {
      replacement = fallback == null ? "" : fallback;
    } else {
      Optional<String> nested = get(nestedKey);
      if (nested.isPresent()) {
        replacement = nested.get();
      } else {
        replacement = fallback == null ? "" : fallback;
      }
      visiting.remove(nestedKey);
    }
    String resolved = value.substring(0, start) + replacement + value.substring(end + 1);
    return resolve(resolved, visiting);
  }

  @Override
  public boolean contains(String key) {
    return get(key).isPresent();
  }

  @Override
  public String get(String key, String defaultValue) {
    return get(key).orElse(defaultValue);
  }

  @Override
  public String getRequired(String key) {
    return get(key)
        .orElseThrow(
            () ->
                new LitheConfigException(
                    LitheConfigException.Reason.MISSING_REQUIRED,
                    key,
                    "missing required configuration key '" + key + "'"));
  }

  @Override
  public int getInt(String key, int defaultValue) {
    return get(key)
        .map(raw -> (Integer) ConfigTypeConverter.convert(Integer.class, key, raw))
        .orElse(defaultValue);
  }

  @Override
  public int requireInt(String key) {
    return (Integer) ConfigTypeConverter.convert(Integer.class, key, getRequired(key));
  }

  @Override
  public long getLong(String key, long defaultValue) {
    return get(key)
        .map(raw -> (Long) ConfigTypeConverter.convert(Long.class, key, raw))
        .orElse(defaultValue);
  }

  @Override
  public long requireLong(String key) {
    return (Long) ConfigTypeConverter.convert(Long.class, key, getRequired(key));
  }

  @Override
  public double getDouble(String key, double defaultValue) {
    return get(key)
        .map(raw -> (Double) ConfigTypeConverter.convert(Double.class, key, raw))
        .orElse(defaultValue);
  }

  @Override
  public double requireDouble(String key) {
    return (Double) ConfigTypeConverter.convert(Double.class, key, getRequired(key));
  }

  @Override
  public boolean getBoolean(String key, boolean defaultValue) {
    return get(key)
        .map(raw -> (Boolean) ConfigTypeConverter.convert(Boolean.class, key, raw))
        .orElse(defaultValue);
  }

  @Override
  public boolean requireBoolean(String key) {
    return (Boolean) ConfigTypeConverter.convert(Boolean.class, key, getRequired(key));
  }

  @Override
  public Duration getDuration(String key, Duration defaultValue) {
    return get(key)
        .map(raw -> (Duration) ConfigTypeConverter.convert(Duration.class, key, raw))
        .orElse(defaultValue);
  }

  @Override
  public Duration requireDuration(String key) {
    return (Duration) ConfigTypeConverter.convert(Duration.class, key, getRequired(key));
  }

  @Override
  public List<String> getList(String key, List<String> defaultValue) {
    Optional<String> raw = get(key);
    if (raw.isEmpty()) {
      return defaultValue == null ? List.of() : List.copyOf(defaultValue);
    }
    @SuppressWarnings("unchecked")
    List<String> values =
        (List<String>) ConfigTypeConverter.convert(new ListOfStringType(), key, raw.get());
    return values;
  }

  @Override
  public <T> T bind(Class<T> recordType) {
    return bind(recordType, "");
  }

  @Override
  public <T> T bind(Class<T> recordType, String prefix) {
    return ConfigBinder.bind(this, recordType, prefix == null ? "" : prefix);
  }

  private static final class ListOfStringType implements java.lang.reflect.ParameterizedType {
    @Override
    public java.lang.reflect.Type[] getActualTypeArguments() {
      return new java.lang.reflect.Type[] {String.class};
    }

    @Override
    public java.lang.reflect.Type getRawType() {
      return List.class;
    }

    @Override
    public java.lang.reflect.Type getOwnerType() {
      return null;
    }
  }
}
