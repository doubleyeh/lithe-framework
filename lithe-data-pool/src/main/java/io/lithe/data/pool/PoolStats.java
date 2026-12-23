package io.lithe.data.pool;

public record PoolStats(
    int total,
    int idle,
    int active,
    int waiters,
    boolean closed,
    long leakedConnections,
    long evictedConnections) {

  public PoolStats(int total, int idle, int active, int waiters, boolean closed) {
    this(total, idle, active, waiters, closed, 0L, 0L);
  }
}
