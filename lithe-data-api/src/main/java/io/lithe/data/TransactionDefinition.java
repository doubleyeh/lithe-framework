package io.lithe.data;

import java.time.Duration;
import java.util.Objects;

/** Immutable transaction attributes. */
public final class TransactionDefinition {

  private final TransactionPropagation propagation;
  private final TransactionIsolation isolation;
  private final boolean readOnly;
  private final Duration timeout;

  private TransactionDefinition(Builder builder) {
    this.propagation = Objects.requireNonNull(builder.propagation, "propagation");
    this.isolation = Objects.requireNonNull(builder.isolation, "isolation");
    this.readOnly = builder.readOnly;
    if (builder.timeout != null && (builder.timeout.isZero() || builder.timeout.isNegative())) {
      throw new DataConfigurationException("transaction timeout must be greater than zero");
    }
    this.timeout = builder.timeout;
  }

  public static TransactionDefinition defaultRequired() {
    return builder().propagation(TransactionPropagation.REQUIRED).build();
  }

  public static TransactionDefinition of(TransactionPropagation propagation) {
    return builder().propagation(propagation).build();
  }

  public static Builder builder() {
    return new Builder();
  }

  public TransactionPropagation propagation() {
    return propagation;
  }

  public TransactionIsolation isolation() {
    return isolation;
  }

  public boolean readOnly() {
    return readOnly;
  }

  public Duration timeout() {
    return timeout;
  }

  public static final class Builder {
    private TransactionPropagation propagation = TransactionPropagation.REQUIRED;
    private TransactionIsolation isolation = TransactionIsolation.DEFAULT;
    private boolean readOnly;
    private Duration timeout;

    private Builder() {}

    public Builder propagation(TransactionPropagation propagation) {
      this.propagation = Objects.requireNonNull(propagation, "propagation");
      return this;
    }

    public Builder isolation(TransactionIsolation isolation) {
      this.isolation = Objects.requireNonNull(isolation, "isolation");
      return this;
    }

    public Builder readOnly(boolean readOnly) {
      this.readOnly = readOnly;
      return this;
    }

    public Builder timeout(Duration timeout) {
      this.timeout = timeout;
      return this;
    }

    public TransactionDefinition build() {
      return new TransactionDefinition(this);
    }
  }
}
