package io.lithe.data.dialect;

import io.lithe.data.TransactionIsolation;
import java.util.Set;

/** Declarative database capability description. */
public record DialectCapabilities(
    boolean batchGeneratedKeys,
    boolean returningClause,
    boolean savepoints,
    boolean streaming,
    boolean upsert,
    Set<TransactionIsolation> supportedIsolations) {
  public DialectCapabilities {
    supportedIsolations = Set.copyOf(supportedIsolations);
  }
}
