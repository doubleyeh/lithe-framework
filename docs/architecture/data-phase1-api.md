# LITHE Data — 模块与 API 现状

> 本文档最初记录 Phase 1 (JDBC Foundation) 契约；随 ORM、事务代理、查询/仓储与编译期元数据/DTO 处理器的落地，已更新为当前仓库状态。历史 Phase 1 契约仍保留在下方「JDBC 基础」章节。

## 模块清单（当前）

| 模块 | 包 | 职责 |
| --- | --- | --- |
| `lithe-data-api` | `io.lithe.data` | 公共契约：`DataAccess`、`DataSession`、`DataTransaction`、`SqlOperations`、`ResultRow`、`RowMapper`、`TypeHandler`/`TypeHandlerRegistry`、`SqlParameter`、`GeneratedKeys`、`@Transactional`、`Transaction*`、`RetryPolicy`/`DataRetry`、异常体系 |
| `lithe-data-jdbc` | `io.lithe.data.jdbc` | JDBC 实现：`JdbcDataAccess`、`JdbcDataSession`、`JdbcSqlOperations`、`JdbcResultRow`、`JdbcParameterBinder`、`NamedSqlParser`、`ColumnResolver` |
| `lithe-data-mapping` | `io.lithe.data.mapping` | 严格 DTO 映射：`@Dto`、`@DtoColumn`、`DtoMappers`（record/bean/constructor）、`DtoMapperProvider`/`DtoMapperSupport` |
| `lithe-data-dialect-api` | `io.lithe.data.dialect` | `Dialect`、`DialectCapabilities` |
| `lithe-data-dialect-mysql` | `io.lithe.data.dialect.mysql` | `MySqlDialect`、`MySqlDataSources` |
| `lithe-data-pool` | `io.lithe.data.pool` | `LitheConnectionPool`、`PoolConfig`、`PoolStats` |
| `lithe-data-query` | `io.lithe.data.query` | `QueryBuilder`、`SqlQuery`、`PageRequest`、`PageResult` |
| `lithe-data-orm` | `io.lithe.data.orm` | `EntityManager`/`EntityManagerFactory`、`PersistenceContext`、`SimpleEntityManager`、`OrmQuery`/`SimpleOrmQuery`、二级缓存、延迟代理、注解与元数据 |
| `lithe-data-repository` | `io.lithe.data.repository` | `Repository`、`SimpleRepository`、`TransactionBoundRepository`、`Repositories` |
| `lithe-data-processor` | `io.lithe.data.processor` | 编译期 `EntityMetadataProcessor`、`DtoMapperProcessor` |
| `lithe-data-starter` | `io.lithe.data.starter` | `LitheData` 组装入口 |

旧 Phase 5 模块 `lithe-jdbc` / `lithe-transaction` 已移除，事务 API 并入 `lithe-data-api`。

## 依赖方向（由 ArchUnit 守护）

- `io.lithe.data..` 不依赖 web / router / http / json / core / di / config / starter / Jackson / SnakeYAML / JDK HttpServer / Netty。
- `io.lithe.data` (api) 为最底层，不依赖 `jdbc` / `orm` / `query` / `mapping` / `repository` / `pool` / `dialect` / `starter` / `processor`。
- `io.lithe.data.jdbc..` 不依赖 `orm` / `query` / `repository` / `pool` / `starter` / `processor`。
- `io.lithe.data.orm..` 不依赖 `jdbc` / `repository` / `starter` / `processor`。
- MySQL 驱动仅允许 `io.lithe.data.dialect.mysql..` 使用。
- `io.lithe..` 各包之间无循环依赖。

## 事务与声明式事务

- `TransactionPropagation`：`REQUIRED`、`REQUIRES_NEW`、`NESTED`、`SUPPORTS`、`MANDATORY`、`NEVER`。
- `TransactionDefinition` 支持传播、隔离级别、只读、超时；`TransactionContext` 仅在当前线程持有上下文，完成后清理。
- `@Transactional` 由 `lithe-aot-processor` 在编译期生成事务代理（如 `Xxx_LitheTxProxy`），并在运行期将当前 `EntityManager` 绑定到事务（`EntityManagerCallback`）。
- `@Transactional(dataSource = "name")` 可将事务代理限定到指定的具名 `DataAccess` bean；默认空值沿用唯一 `DataAccess`，同一 bean 内多个事务方法的 dataSource 必须一致。
- `EntityManagerFactory.inTransaction()` 复用 `currentEntityManager()`：与 `@Transactional` 代理共享同一事务绑定的 `EntityManager` 和 `PersistenceContext`（Identity Map），由事务同步器在 beforeCommit 统一 flush、afterCompletion 关闭。
- `NESTED` 回滚到 savepoint 时，`TransactionSynchronization.beforeSavepoint` / `afterSavepointRollback` 通知 ORM 恢复 `PersistenceContext`：savepoint 后新增的实体被 detach，被修改/删除的实体恢复字段值、快照、状态与身份映射，与数据库一致。显式命名 savepoint API（`DataSession.createSavepoint` / `rollbackToSavepoint` / `releaseSavepoint`）同样触发同步。

## ORM 能力

- 注解：`@Entity`、`@Table`、`@Id`、`@Column`、`@GeneratedValue`（`IDENTITY` / `SEQUENCE` / `ASSIGNED`，SEQUENCE 支持 `sequenceName`，默认 `<table>_seq`）、`@Version`、`@Transient`、`@Embedded`/`@Embeddable`、`@OneToOne`、`@OneToMany`、`@ManyToOne`、`@ManyToMany`、`@JoinColumn`、`@JoinTable`、`@FetchType`、生命周期回调注解、`@CascadeType`、`LockModeType`、`FlushMode`。
- SEQUENCE 主键生成通过 `Dialect.sequenceNextValSql(sequenceName)` 在 INSERT 前取 nextval；不支持序列的方言（如 MySQL）抛出 `UnsupportedOperationException`。
- `EntityManager`/`EntityManagerFactory`：`PersistenceContext` 提供 Identity Map 与脏检查、Unit of Work、级联、懒加载代理（Byte Buddy）、乐观/悲观锁、二级缓存。
- `OrmQuery` / `QueryBuilder`：分页、投影、排序、`joinFetch`（owning to-one 用 LEFT JOIN 单查询，反向集合 ONE_TO_MANY/MANY_TO_MANY 用批量 IN 查询避免重复父行）、条件构造。
- 编译期 `EntityMetadataProcessor` 生成实体元数据；`DtoMapperProcessor` 生成编译期 DTO Mapper。

## JDBC 基础（Phase 1 契约）

- `DataAccess`：queryOne/query/list/stream/forEach/queryNamed/queryOneNamed/queryScalar/queryForLong/update/updateNamed/insert/insertNamed/insertReturningKeys/insertNamedReturningKeys/batchUpdate/execute/withTimeout/withFetchSize；默认方法委托 `SqlOperations`。
- `DataSession`：`sql()`、`isActive()`，事务绑定会话。
- `ResultRow`：命名 + 1-based 位置访问、NULL 安全 getter、BigDecimal 精确整数转换、Java time/UUID/Enum。
- `TypeHandler<T>`、`ParameterBinder`、`TypeHandlerRegistry`：绑定与 `ResultRow.get(Class)` 集成；`SqlParameter` 支持显式 jdbcType、NULL、自定义 TypeHandler。
- `Dialect`：标识符引用校验、分页、LIKE 转义、forUpdate/forShare、能力声明（streaming、batchGeneratedKeys、savepoints、upsert、隔离级别）。
- 标准 `javax.sql.DataSource` 输入；从不关闭用户 DataSource；非事务操作独占并关闭连接，事务结束释放连接；ResultSet/Statement/Connection 在异常与正常路径均释放。
- 真游标流式：`TYPE_FORWARD_ONLY`/`CONCUR_READ_ONLY`、`fetchSize`、首行 lazily 打开；`Stream`/`forEach` 早退与异常时释放资源，保留主异常并把 close 失败作为 suppressed。
- MySQL 流式配置由 `MySqlDataSources` 强制（`useCursorFetch=true`、`useServerPrepStmts=true`、`rewriteBatchedStatements=true`）。
- 仅使用 `PreparedStatement` 绑定参数；命名参数解析器处理引号、反斜杠/双写引号转义、注释（`#`、`--`、`/* */`）、`::` 类型转换。
- 查询超时 -> `Statement.setQueryTimeout`；`SQLTimeoutException`/HY008 -> `DataTimeoutException`；`SQLException` 包装时保留 cause/SQLState/vendorCode。
- 事务：REQUIRED 加入或新建；REQUIRES_NEW 挂起外层；NESTED savepoint；SUPPORTS/MANDATORY/NEVER；隔离、只读、超时生效；原 autoCommit/isolation/readOnly 复原；嵌套 REQUIRED 失败标记 rollback-only；checked 异常回滚并包装为 `TransactionException` 保留 cause；回滚失败作为 suppressed。

## DTO 映射

- `DtoMappers.record/bean/constructor` + `ConcurrentHashMap` 元数据缓存；`@DtoColumn` 覆盖；默认 camelCase -> snake_case。
- 严格模式：基本类型 NULL、不支持的字段/参数类型、不可用的构造器参数名均抛出 `MappingException`。
- 编译期 `@Dto` Mapper 由 `lithe-data-processor` 生成，可替代运行时反射映射。

## 测试

- 本地 MySQL 集成测试使用 `LITHE_TEST_MYSQL_URL` / `LITHE_TEST_MYSQL_USER` / `LITHE_TEST_MYSQL_PASSWORD`，缺省时以 JUnit assumption 跳过；CI 使用 MySQL 8.4 服务。
- 覆盖 CRUD、参数绑定、生成键、批处理、DTO 映射、TypeHandler、命名解析、流式游标与资源泄漏跟踪、事务传播与隔离、超时、ORM 元数据/实体管理/关系/级联/懒加载/二级缓存/并发、查询构建与仓储、编译期处理器、连接池。
