# NOVA Phase 5 — Data Access API Contract

Status: Implemented and verified.

## Modules

- `nova-jdbc`: depends on `nova-common`, `nova-config`. H2 is test-only.
- `nova-transaction`: depends on `nova-jdbc`.

## JDBC (`io.nova.jdbc`)

- `NovaDataException` with reasons `INVALID_CONFIGURATION, CONNECTION_FAILED, POOL_EXHAUSTED, POOL_CLOSED, SQL_ERROR, MAPPING_FAILED, NAMED_PARAMETER, TRANSACTION_FAILED`, preserving SQL state/error code/cause.
- `JdbcConfig`: `@ConfigObject(prefix = "nova.datasource")` record: url, username, password, optional driverClassName, maxPoolSize (default 10), connectionTimeout (default 30s).
- `ConnectionProvider extends AutoCloseable`: `getConnection()`, idempotent `close()`.
- `DriverManagerConnectionProvider`: non-pooled provider.
- `PooledConnectionProvider`: bounded thread-safe pool:
  - max pool size, timed wait with `POOL_EXHAUSTED`
  - proxy `Connection` returns physical connection on logical close
  - release resets autoCommit (rolls back uncommitted work), clears warnings, discards broken connections
  - idempotent close releases all physical connections; subsequent acquire fails with `POOL_CLOSED`
  - metrics `activeCount()`, `idleCount()`, `createdCount()`
- `ConnectionBinding`: thread-bound connection for transaction participation.
- `RowMapper<T>`: maps current `ResultSet` row.
- `JdbcOperations` / `JdbcTemplate`:
  - `update`, `updateNamed`
  - `query`, `queryNamed`
  - `queryOne`, `queryOneNamed` (fails when multiple rows)
  - `queryForLong`, `execute`
  - positional `?` binding and named `:param` binding (ignores quoted SQL literals, rejects missing parameters)
  - uses `ConnectionBinding` connection when a transaction is active, otherwise acquires and closes/releases from provider
  - SQL errors wrapped in `NovaDataException(SQL_ERROR)` preserving SQLException cause, SQLState, error code.

## Transactions (`io.nova.transaction`)

- `TransactionCallback<T>`: work executed inside transaction.
- `TransactionStatus`: `isNewTransaction()`, `isCompleted()`, `isRollbackOnly()`, `setRollbackOnly()`.
- `TransactionManager`: `begin()`, `commit(status)`, `rollback(status)`, default `execute(callback)` with rollback on runtime/error/checked failure.
- `JdbcTransactionManager`:
  - JDBC local transactions with autoCommit disabled on acquired connection
  - binds connection to current thread; nested `begin()` joins outer transaction (REQUIRED-style participation)
  - nested commit decrements participation depth; nested rollback marks outer rollback-only
  - outer commit fails with rollback when marked rollback-only
  - commit/rollback cleanup restores autoCommit, unbinds thread context and closes/releases connection
  - concurrent transactions on different threads use independent connections
  - checked callback failures wrap in `NovaDataException(TRANSACTION_FAILED)` preserving cause; runtime failures preserved after rollback.
