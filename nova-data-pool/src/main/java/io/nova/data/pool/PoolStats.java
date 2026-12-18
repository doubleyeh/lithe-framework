package io.nova.data.pool;

public record PoolStats(int total, int idle, int active, int waiters, boolean closed) {}
