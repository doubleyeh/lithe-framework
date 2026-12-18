# NOVA Data — Phase 1 (JDBC Foundation) Contract & Delivery

Aligned with orm.md v2.0 §27 Phase 1. Verified against local MySQL 8.4.9.
Phases 2-5 (ORM EntityManager/PersistenceContext/Identity Map/Unit of Work/relations/query builder/repository/cache) are NOT implemented yet and require Phase 1 acceptance before starting.

## Modules created

- nova-data-api: public contracts, exceptions, TypeHandler SPI/registry, transaction attributes, ResultRow, RowMapper
- nova-data-jdbc: DataAccess, streaming cursor, parameter binding, generated keys, batch, transactions, resource management
- nova-data-mapping: strict cached DTO mappers (records, beans, explicit constructors), @DtoColumn
- nova-data-dialect-api: Dialect + DialectCapabilities
- nova-data-dialect-mysql: MySqlDialect, MySqlDataSources streaming URL/DataSource factory (useCursorFetch, useServerPrepStmts, rewriteBatchedStatements)

Old Phase 5 modules nova-jdbc/nova-transaction were superseded and removed.

## Public API highlights

- DataAccess: queryOne/query/list/stream/forEach/queryNamed/queryOneNamed/queryScalar/queryForLong/update/updateNamed/insert/insertNamed/insertReturningKeys/insertNamedReturningKeys/batchUpdate/execute/withTimeout/withFetchSize; default methods delegate to SqlOperations
- DataSession: same convenient methods plus sql(), isActive(); transaction-bound session
- DataTransaction: required/requiresNew/supports/mandatory/never/execute(TransactionDefinition, callback)
- TransactionPropagation: REQUIRED, REQUIRES_NEW, SUPPORTS, MANDATORY, NEVER
- TransactionIsolation, TransactionDefinition (propagation, isolation, readOnly, timeout)
- ResultRow: named + 1-based positional access, NULL-safe nullable getters, BigDecimal exact integer conversion, Java time/UUID/Enum
- RowMapper: T map(ResultRow)
- TypeHandler<T>, ParameterBinder, TypeHandlerRegistry (register/find; integrated for binding and ResultRow.get(Class))
- SqlParameter: explicit jdbcType, NULL, custom TypeHandler
- GeneratedKeys
- Exceptions: DataAccessException base with sqlState/vendorCode; SqlExecutionException, DataTimeoutException, DataResourceException, DataIntegrityException, DataConstraintViolationException, MappingException, NonUniqueResultException, TransactionException, DataConfigurationException, PersistenceException, EntityNotFoundException, OptimisticLockException, LazyInitializationException, QueryException
- Dialect: quoteIdentifier validation, pagination, like escaping, forUpdate/forShare clauses, capabilities (streaming, batchGeneratedKeys, savepoints, upsert, isolation levels)

## JDBC behavior

- Standard javax.sql.DataSource input; never closes user DataSource; owns and closes connections for non-tx ops, releases after tx, closes ResultSet/Statement/Connection on normal/exception paths
- True cursor streaming: TYPE_FORWARD_ONLY/CONCUR_READ_ONLY PreparedStatement, fetchSize applied, lazy cursor opens on first advance; Stream AutoCloseable; onClose/early close/exception closes resources; normal exhaustion closes resources; closed stream rejects further reads
- forEach streams row-by-row, always releases on normal/early exception, preserves primary exception with suppressed close failure
- MySQL streaming config enforced by MySqlDataSources (useCursorFetch=true, useServerPrepStmts=true, rewriteBatchedStatements=true)
- PreparedStatement parameter binding only; named parameter parser handles quotes, backslash/doubled quote escapes, comments (#, --, /* */), :: casts
- Generated keys extracted from JDBC generated keys ResultSet
- Batch update uses JDBC executeBatch (MySQL driver may return SUCCESS_NO_INFO=-2 when batching rewritten)
- Query timeout -> Statement.setQueryTimeout; SQLTimeoutException/HY008 -> DataTimeoutException
- SQLException wrapped preserving cause/SQLState/vendor code

## Transaction behavior

- REQUIRED joins existing same-thread transaction or creates new connection/transaction
- REQUIRES_NEW suspends active transaction context and runs independent transaction; inner commit survives outer rollback
- SUPPORTS joins or runs without transaction; MANDATORY requires existing; NEVER forbids existing
- Isolation, readOnly, and timeout applied; original autoCommit/isolation/readOnly restored on cleanup; connection closed (or returned to pool)
- Nested REQUIRED failure marks transaction rollback-only; outer commit rolls back and throws TransactionException
- Runtime callback failures roll back and propagate original; checked failures roll back and wrap TransactionException preserving cause; rollback failures added as suppressed to primary; commit failures wrapped with SQLState/vendor code
- No cross-thread propagation; ThreadLocal used only for current-thread explicit transaction context and cleared on completion

## DTO mapping

- DtoMappers.record/bean/constructor with ConcurrentHashMap metadata cache
- @DtoColumn override; default camelCase -> snake_case
- Strict: primitive NULL, unsupported field/parameter types, unavailable constructor parameter names fail explicitly with MappingException
- Record canonical constructor, no-arg bean field mapping, explicit constructor parameter mapping

## Tests (local MySQL 8.4.9)

Environment for local verification:
- NOVA_TEST_MYSQL_URL (jdbc:mysql://localhost:3306/nova_data_test?...)
- NOVA_TEST_MYSQL_USER
- NOVA_TEST_MYSQL_PASSWORD
Tests skip with explicit assumption if env is absent (no fake pass); CI workflow configures MySQL service/env.

Covered:
- MySQL CRUD, positional/named parameters, NULL/explicit JDBC type, generated keys, batch, DTO record mapping, custom TypeHandler registry, named parser literals/escapes/comments
- Types: String, Integer/Long/Decimal/Boolean, LocalDate, LocalTime, LocalDateTime, Instant, UUID, Enum, Tag custom type
- Streaming: limit/early close, iterator early exit, forEach full, forEach early exception, mapper exception, virtual-thread concurrent streams, connection leak tracking via TrackingDataSource
- Transactions: commit, runtime rollback, checked exception rollback, nested rollback-only, REQUIRES_NEW survival, MANDATORY/NEVER/SUPPORTS rules, READ_COMMITTED isolation check, query timeout timeout exception, virtual-thread concurrent transactions, connection balance
- Errors: invalid SQL SQLState 42S02, closed DataAccess rejection, missing database connection failure with cause
- MySQL dialect unit tests (identifier validation, pagination, LIKE escape, capabilities, streaming URL normalization)
- DTO mapper unit tests (record/bean/constructor, cache, strict failures)

## Known gaps vs orm.md v2.0

- ORM Phase 2 (Entity annotations/metadata processor/EntityManager/PersistenceContext/Identity Map/Unit of Work/Dirty Checking/Flush), Phase 3 (relations/cascade/fetch/optimistic & pessimistic locks), Phase 4 (ORM query/QueryBuilder/Repository/pagination/join/projection), Phase 5 (secondary cache/more dialects/advanced batching/benchmarks) are not implemented yet.
- QueryBuilder, Repository, pagination helpers, MySQL upsert/lock SQL generation methods beyond clauses, secondary cache, declarative transaction annotations are future phases.
- Testcontainers not used locally (no Docker); MySQL 8.4.9 local instance used for integration verification; CI workflow uses MySQL 8.4 service with same env contract.
- Load/stress/memory benchmarks for streaming not yet established (functional streaming + resource tracking verified).
