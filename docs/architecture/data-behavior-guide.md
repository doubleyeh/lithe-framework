# LITHE Data v2.0 Behavior Guide

## Transaction semantics

- `REQUIRED` joins an active transaction or starts one; `REQUIRES_NEW` suspends the active
  transaction; `SUPPORTS` participates or runs without a transaction; `MANDATORY` requires an
  active transaction; `NEVER` rejects an active transaction; `NESTED` creates a JDBC savepoint in
  an active transaction and rolls back only to that savepoint on failure.
- `TransactionDefinition.readOnly()` sets connection read-only state and rejects writes through
  `JdbcSqlOperations` with `TransactionException`.
- `DataSession` exposes explicit `createSavepoint`, `rollbackToSavepoint`, and `releaseSavepoint`.
- `DataRetry` / `RetryPolicy` retry `OptimisticLockException` and `DataDeadlockException` by
  default with bounded exponential backoff. Retries are opt-in and never implicit.

## Exception mapping

| Conditions | Exception |
|---|---|
| Optimistic `@Version` conflict | `OptimisticLockException` |
| MySQL deadlock (SQLState `40001`, error `1213`) | `DataDeadlockException` (extends `SqlExecutionException`) |
| Query timeout, client-side cancellation, `SQLTimeoutException`, `HY008` | `DataTimeoutException` |
| Read-only transaction write | `TransactionException` |
| Transaction configuration/commit/rollback failure | `TransactionException` |
| Closed persistence context lazy access | `LazyInitializationException` |
| Missing required association or invalid mapping state | `PersistenceException` / `MappingException` |
| Other SQL failures | `SqlExecutionException` |

## Loading and Identity Map

- `find` resolves through the Identity Map first; repeated access returns the same object.
- `getReference` returns a lazy proxy without issuing SQL; accessing it after context close throws
  `LazyInitializationException`. Use getters/methods on proxies; direct field access can bypass
  bytecode interception in the same package.
- LAZY `ManyToOne` and owning/inverse `OneToOne` load on first method access, reuse Identity Map
  entries, and reject access after context close/commit. Already initialized state remains readable.
- LAZY `OneToMany` and `ManyToMany` collections load in batches using `IN` chunks bounded by
  `EntityManagerFactory.builder().batchSize(n)` (no N+1 query per owner).
- `OrmQuery.fetch` batches to-one associations and initializes collection associations;
  `OrmQuery.joinFetch` performs a single `LEFT JOIN` materialization for owning to-one relations.
- `OrmStatistics` exposes identity hit, find, query, insert, update, delete, batch statement,
  relation batch load, and join fetch counters.
- Lifecycle callbacks `@PrePersist`, `@PostPersist`, `@PreUpdate`, `@PostUpdate`, `@PreRemove`,
  `@PostRemove`, `@PostLoad` are invoked in persistence operation order; callback exceptions stop
  the operation and participate in transaction rollback.

## Cascade and relations

- Cascades (`PERSIST`, `MERGE`, `REMOVE`, `REFRESH`, `DETACH`) run only for relations configured
  with the matching cascade type. Unconfigured relations are untouched.
- Cycle guards prevent infinite recursion in bidirectional graphs; insert ordering follows owning
  to-one foreign-key dependencies and reports cyclic insert dependencies explicitly.
- `orphanRemoval` supports `OneToMany` and owning `OneToOne`; removing an orphan invokes the child's
  configured cascades.
- `ManyToMany` supports owning side, `mappedBy`, bidirectional collection sync, join-table updates,
  deduplicated rows, and join-row cleanup on owner/target deletion. Changes only on the inverse
  collection do not alter the database unless the owning collection is updated.
- ORM batch inserts/updates group consecutive statements with identical SQL up to the configured
  `batchSize`; identity inserts retrieve generated keys in row order.

## Declarative transaction integration

- Inside an active LITHE transaction, `EntityManagerFactory.currentEntityManager()` lazily opens one
  `EntityManager` bound to the transaction in the `TransactionContext`; repeated calls within the
  same transaction return the same instance and `PersistenceContext`.
- `FlushMode.COMMIT` flushes bound entity managers before commit; `MANUAL` leaves flushing to the
  application. Bound entity managers are closed after transaction completion (commit or rollback).
- `REQUIRES_NEW` binds a separate entity manager to the new transaction and restores the outer
  bound entity manager when it completes.
- `LitheData.repository(Class)` and `Repositories.transactional(...)` resolve the current
  transaction-bound entity manager per repository operation; they require an active transaction.
- Calling `currentEntityManager()` without an active transaction throws `PersistenceException`.

## Connection pool

`LitheConnectionPool` is an optional JDK-only `DataSource` module. Returning a connection rolls back
uncommitted work, resets `autoCommit=true` and `readOnly=false`, validates idle connections on
borrow, enforces borrow timeout, and reports `PoolStats`. It does not depend on Spring.
