package io.lithe.json;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** Immutable JSON configuration. */
public final class JsonConfig {

  public static final long DEFAULT_MAX_INPUT_SIZE = 1024L * 1024L;

  private final long maxInputSize;
  private final boolean writeLongAsString;
  private final Map<Class<?>, Function<Object, ?>> serializers;

  private JsonConfig(Builder builder) {
    this.maxInputSize = builder.maxInputSize;
    this.writeLongAsString = builder.writeLongAsString;
    this.serializers = Collections.unmodifiableMap(new LinkedHashMap<>(builder.serializers));
  }

  public static Builder builder() {
    return new Builder();
  }

  public long maxInputSize() {
    return maxInputSize;
  }

  public boolean writeLongAsString() {
    return writeLongAsString;
  }

  /** Custom serializers registered for exact Java types; keys are never null. */
  public Map<Class<?>, Function<Object, ?>> serializers() {
    return serializers;
  }

  /** Builder for {@link JsonConfig}. */
  public static final class Builder {
    private long maxInputSize = DEFAULT_MAX_INPUT_SIZE;
    private boolean writeLongAsString;
    private final Map<Class<?>, Function<Object, ?>> serializers = new LinkedHashMap<>();

    private Builder() {}

    public Builder maxInputSize(long maxInputSize) {
      this.maxInputSize = maxInputSize;
      return this;
    }

    public Builder writeLongAsString(boolean writeLongAsString) {
      this.writeLongAsString = writeLongAsString;
      return this;
    }

    public Builder writeLongAsString() {
      this.writeLongAsString = true;
      return this;
    }

    /**
     * Registers a converter for values of the exact type {@code type}; the converter result is
     * encoded recursively by the codec.
     */
    public <T> Builder serializer(Class<T> type, Function<? super T, ?> converter) {
      Objects.requireNonNull(type, "type");
      Objects.requireNonNull(converter, "converter");
      serializers.put(type, value -> converter.apply(type.cast(value)));
      return this;
    }

    public JsonConfig build() {
      if (maxInputSize <= 0) {
        throw new IllegalArgumentException("maxInputSize must be greater than 0");
      }
      return new JsonConfig(this);
    }
  }
}
