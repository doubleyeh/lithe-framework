# LITHE Data v2.0 Known Limitations

- Lazy proxies are bytecode subclasses; direct field reads inside the same package can bypass
  interception. Access lazy associations through getters or public methods.
- `joinFetch` supports owning to-one associations (`ManyToOne`, owning `OneToOne`). Inverse
  `OneToMany`/`ManyToMany` join fetches are not implemented; use `fetch` for batched collection
  initialization.
- Lock wait timeout scheduling uses the configured timeout with millisecond cancellation plus JDBC
  `setQueryTimeout` as a driver fallback. Very short timeouts depend on driver cancellation latency.
- Deadlocks and optimistic locks are translated to exceptions; retrying is explicit through
  `RetryPolicy`/`DataRetry`, not automatic.
- Sequence generation is unsupported for entity IDs; identity and assigned IDs are supported.
- ORM batching groups consecutive statements with identical SQL and column layouts; interleaved
  entity types or differing dirty column sets start a new batch group.
- Orphan removal supports `OneToMany`, owning `OneToOne`, and inverse `OneToOne` (when the owning
  mapping is reachable).
- The optional connection pool provides validation, timeout, rollback/reset on return, and stats,
  but does not implement connection leak detection or background eviction.
- JMH results are short local single-machine measurements recorded in
  `benchmarks/lithe-data-jmh/RESULTS.md`; they are not production capacity guarantees.
