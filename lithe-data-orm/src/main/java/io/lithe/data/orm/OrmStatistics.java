package io.lithe.data.orm;

/** Diagnostic counters for a single EntityManager lifecycle. */
public record OrmStatistics(
    long identityMapHits,
    long finds,
    long queries,
    long inserts,
    long updates,
    long deletes,
    long batchStatements,
    long relationBatchLoads,
    long joinFetches) {

  public static OrmStatistics empty() {
    return new OrmStatistics(0, 0, 0, 0, 0, 0, 0, 0, 0);
  }
}
