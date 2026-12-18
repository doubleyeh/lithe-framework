package io.nova.json;

/** Immutable JSON configuration. */
public final class JsonConfig {

  public static final long DEFAULT_MAX_INPUT_SIZE = 1024L * 1024L;

  private final long maxInputSize;

  private JsonConfig(Builder builder) {
    this.maxInputSize = builder.maxInputSize;
  }

  public static Builder builder() {
    return new Builder();
  }

  public long maxInputSize() {
    return maxInputSize;
  }

  /** Builder for {@link JsonConfig}. */
  public static final class Builder {
    private long maxInputSize = DEFAULT_MAX_INPUT_SIZE;

    private Builder() {}

    public Builder maxInputSize(long maxInputSize) {
      this.maxInputSize = maxInputSize;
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
