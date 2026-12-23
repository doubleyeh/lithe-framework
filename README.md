# LITHE Framework

> Java 21 + 编译期优先的轻量 Web/ORM 框架，零 Spring 依赖，注解与开发体验对标 Spring Boot。Maven 坐标：`io.github.doubleyeh.lithe:lithe-*`。下方是快速上手与当前功能状态；其后为完整架构规范。

## 快速上手

### 依赖与构建

```bash
mvn verify                 # 全量测试 + Spotless 格式检查 + 依赖分析
mvn install -DskipTests    # 安装快照到本地仓库
```

在应用中引入 `io.github.doubleyeh.lithe:lithe-starter:0.1.0-SNAPSHOT`（BOM：`io.github.doubleyeh.lithe:lithe-bom`）。

### 最小 HTTP 应用

```java
import io.lithe.common.HttpMethod;
import io.lithe.starter.Lithe;

public class Main {
  public static void main(String[] args) {
    Lithe.create()
        .get("/hello", (req, res) -> res.text("hello lithe"))
        .get("/echo", (req, res) -> res.json(java.util.Map.of("path", req.path())))
        .start();
  }
}
```

### 流式响应（SSE / 文件下载）

```java
app.get("/events", (req, res) -> {
  res.header("Cache-Control", "no-cache");
  try (StreamingResponse stream = res.stream("text/event-stream")) {
    for (int i = 0; i < 10; i++) {
      stream.text("data: " + i + "\n\n");
    }
  }
});
```

### 编译期 AOT Bean 与声明式事务

```java
@Component
public class UserService {
  @Transactional(propagation = TransactionPropagation.REQUIRED)
  public void save(User user) { /* ... */ }

  @Transactional(dataSource = "audit", readOnly = true)
  public long countAudit() { /* ... */ }
}
```

`lithe-aot-processor` 在编译期生成 `UserService_LitheTxProxy` 与 `UserService_LitheBeanDefinition`；通过 `AotRegistry.load()` 装配即可生效。`dataSource` 用于多 `DataAccess` bean 场景，省略时按唯一 `DataAccess` 解析。

### 管理端点与中间件

```java
InMemoryMetrics metrics = new InMemoryMetrics();
ManagementEndpoints.builder(metrics, () -> runtimeStatusTracker.status())
    .build()
    .handlers()
    .forEach(app::get); // /health、/metrics (JSON)、/metrics/prometheus (Prometheus 文本)

app.use(RequestLimitMiddleware.builder()
    .maxConcurrentRequests(64)
    .timeout(Duration.ofSeconds(5))
    .build()); // 超限 429，超时 504
```

### 数据访问与 ORM

```java
LitheData data = LitheData.create(
    MySqlDataSources.create(jdbcUrl, user, password));
EntityManagerFactory emf = EntityManagerFactory.builder(data.dataAccess(), MySqlDialect.INSTANCE)
    .loadGeneratedMetadata(Main.class.getClassLoader())
    .build();

emf.inTransaction(em -> {
  User user = new User();
  user.name = "lithe";
  em.persist(user);
  return null;
});
```

`emf.inTransaction` 与 `@Transactional` 代理共享事务绑定的 `EntityManager` / `PersistenceContext`（Identity Map）。PostgreSQL 用户可使用 `lithe-data-dialect-postgresql` 的 `PostgreSqlDialect` 启用 `GenerationType.SEQUENCE`。

## 当前功能状态

| 领域 | 状态 | 关键模块 |
| --- | --- | --- |
| HTTP 1.1 / 虚拟线程 / staged shutdown | 已实现 | `lithe-http-api`、`lithe-http-jdk` |
| 流式响应（chunked / SSE / 下载） | 已实现 | `HttpResponse`、`ResponseContext.stream` |
| 路由（segment trie、路径参数、405/HEAD/OPTIONS） | 已实现 | `lithe-router` (`TreeRouter`) |
| Web 中间件、异常处理、JSON、Multipart | 已实现 | `lithe-web`、`lithe-json-jackson` |
| AOT 编译期 Bean / 路由 / 事务代理 | 已实现 | `lithe-aot`、`lithe-aot-processor` |
| IOC、配置、YAML、编译期校验 | 已实现 | `lithe-di`、`lithe-config*`、`lithe-validation*` |
| JDBC、事务传播（含 NESTED savepoint）、连接池 | 已实现 | `lithe-data-jdbc`、`lithe-data-pool` |
| ORM（Identity Map、脏检查、级联、懒加载、二级缓存、SEQUENCE、joinFetch）、仓储、DTO Mapper | 已实现 | `lithe-data-orm`、`lithe-data-query`、`lithe-data-repository`、`lithe-data-processor` |
| MySQL / PostgreSQL 方言 | 已实现 | `lithe-data-dialect-mysql`、`lithe-data-dialect-postgresql` |
| 可观测性（requestId、日志、指标、/health、/metrics、Prometheus、SLF4J 桥接） | 已实现 | `lithe-observability` |
| 韧性（请求超时、并发限制、泄漏检测、空闲驱逐） | 已实现 | `lithe-web`、`lithe-data-pool` |
| Netty / HTTP2 / WebSocket / TLS / Native Image 构建验证 | 未实现 | — |

---

## Master Architecture Specification
### Version 1.0 — Architecture Baseline

**Project:** LITHE Framework  
**Slogan:** Build a Better Java Web Foundation.  
**Language:** Java  
**Minimum JDK:** Java 21 LTS  
**Build System:** Maven  
**Architecture Status:** Architecture Baseline  
**Document Purpose:** Authoritative architecture specification for implementation and review.

---

# 1. Project Vision

## 1.1 Mission

LITHE Framework 是一个全新的 Java Web Framework，目标是成为 Spring Boot 的独立替代方案。

LITHE 不以兼容 Spring 为目标，不复制 Spring 的历史架构，也不依赖 Spring 的核心实现。

LITHE 要建立自己的编程模型、运行时架构和开发者体验。

目标是：

- 企业级生产能力。
- 清晰、简单、可预测的开发体验。
- 高性能和可量化的性能表现。
- 可替换的底层技术实现。
- 模块化、可维护的架构。
- 面向 AI 辅助开发的清晰 API 和工程规范。
- 长期演进时保持公共 API 稳定。

## 1.2 Core Principles

### Principle 1：Simple First

优先选择简单、直接、可维护的设计。

不要为了抽象而抽象，不要为尚未发生的需求构建复杂架构。

### Principle 2：Explicit over Magic

明确配置优先于隐式魔法。

框架可以提供便捷默认值，但关键行为必须可理解、可追踪。

### Principle 3：Compile-time First

能在编译期或启动阶段完成的工作，不要无理由推迟到每次请求执行时。

允许必要反射，不追求绝对零反射。

### Principle 4：Modular by Design

模块职责清晰，依赖方向明确，不允许循环依赖。

公共 API 不暴露底层实现类型。

### Principle 5：Performance Must Be Measurable

性能目标必须通过基准测试验证。

不允许仅凭主观判断宣称性能更好。

### Principle 6：Production Ready

必须考虑错误处理、资源释放、并发安全、超时、关闭过程和异常场景。

### Principle 7：AI Friendly

公共 API、目录结构、异常、配置和扩展机制应具有一致性。

代码应容易被人类和 AI 阅读、理解、修改和测试。

## 1.3 Explicit Non-goals

LITHE 不做以下事情：

- 不兼容 Spring API。
- 不以 Spring 注解作为设计基础。
- 不追求替换所有 Java 企业生态。
- 不在第一阶段实现完整 ORM。
- 不在第一阶段实现完整 Security。
- 不在第一阶段实现完整 DI 容器。
- 不强制采用 Reactive 编程模型。
- 不追求没有实际收益的零反射。
- 不为未来可能出现的功能提前建设大量空模块。

---

# 2. Technology Baseline

| Area | Decision |
|---|---|
| Java | Java 21 LTS |
| Build | Maven |
| Encoding | UTF-8 |
| Source encoding | UTF-8 |
| Compiler release | 21 |
| Default HTTP model | Blocking API |
| Concurrency | Virtual Threads |
| Default JSON implementation | Jackson adapter |
| Initial HTTP implementation | JDK HTTP Server adapter |
| Router implementation | Linear Router |
| Testing | JUnit 5 |
| Architecture tests | ArchUnit |
| Dependency rules | Maven Enforcer |
| Documentation | Markdown + ADR |

具体第三方依赖版本由 BOM 集中管理。不得在各模块中随意声明版本。

所有模块必须使用 Java 21 作为编译目标。

不得使用 Java 21 Preview API 作为基础功能依赖。

特别是 Java 21 的 ScopedValue 仍属于 Preview API，不得作为第一阶段上下文传播的基础。

---

# 3. Architecture Overview

## 3.1 Layered Architecture

LITHE 采用分层、模块化架构。

主要分为：

1. Common Layer
2. Core Layer
3. Web Layer
4. HTTP SPI Layer
5. HTTP Runtime Adapter Layer
6. JSON SPI Layer
7. JSON Adapter Layer
8. Starter Layer

## 3.2 Module Responsibilities

### lithe-common

基础公共模块。

职责：

- LitheException
- 基础错误码
- HttpMethod（Router 与 HTTP API 共用的 HTTP 方法类型）
- 通用不可变类型
- 必要的基础工具

限制：

- 不依赖其他 LITHE 模块。
- 不包含 Web、HTTP、DI 等具体业务实现（HttpMethod 属于共享基础类型，不包含行为实现）。
- 禁止演变成巨型工具类集合。

### lithe-core

框架核心编排模块。

职责：

- 应用状态机（ApplicationState）。
- 生命周期参与者与组件（ApplicationComponent、LifecycleParticipant）注册。
- 启动与关闭编排（包含超时与强制关闭策略）。
- 组件逆序清理与资源释放协调。
- 未来 DI 容器的集成入口（DI 作为生命周期参与者接入）。

限制：

- 只依赖 lithe-common（未来依赖 lithe-di）。
- 不依赖 lithe-web、lithe-router、lithe-json、lithe-http-api。
- 不依赖具体 HTTP Runtime 实现。
- 不依赖具体 JSON 实现。
- 不负责具体路由匹配算法。
- 不提供公共应用入口（公共入口 Lithe 由 lithe-starter 提供）。
- 不承担 ORM、Security 等未来模块的实现。

### lithe-router

独立路由匹配内核。

职责：

- RouteDefinition
- RouteTableBuilder
- Router
- MatchResult
- PathParams
- 路由冲突检查
- 路由表冻结
- 路由匹配

限制：

- 仅依赖 lithe-common。
- 不依赖 lithe-web。
- 不依赖 HTTP Runtime。
- 不依赖 Handler。
- 不依赖 ApplicationContext。
- 不承担 HTTP 响应生成。

### lithe-http-api

传输无关的 HTTP SPI。

职责：

- HttpHandler（传输层请求处理契约，不依赖 Web Handler）
- HttpRequest
- HttpResponse
- HttpServer
- HttpServerProvider
- HttpServerConfig
- Header
- Request Body
- Response Body
- 传输能力描述

限制：

- 不依赖 JDK HttpServer。
- 不依赖 Netty。
- 不依赖 Web Handler。
- 不暴露底层 Runtime 类型。

### lithe-http-jdk

JDK HTTP Server 适配器。

职责：

- 实现 lithe-http-api。
- 使用 JDK HttpServer。
- 将底层请求映射为 LITHE 请求模型。
- 将 LITHE 响应映射为底层响应。
- 管理底层 Server 和执行器资源。

限制：

- 不能将 JDK HttpExchange 暴露到公共 API。
- 不能让 lithe-core 依赖本模块。

### lithe-json

JSON SPI。

职责：

- JSON 编码和解码接口。
- Type 支持。
- JSON 配置契约。
- 输入大小限制。
- JSON 异常契约。

限制：

- 不暴露 Jackson 类型。
- 不依赖具体 JSON 实现。

### lithe-json-jackson

Jackson 适配器。

职责：

- 实现 lithe-json。
- 将 LITHE JSON 操作映射到 Jackson。
- 管理 Jackson 特定配置。

限制：

- Jackson API 不得进入 LITHE 公共 API。

### lithe-web

Web 编程模型。

职责：

- Controller 或 Handler 编程模型。
- RequestContext。
- ResponseContext。
- Middleware。
- ExceptionHandler。
- 路由到 Handler 的绑定。
- HTTP 请求与 Web 执行流程衔接。

限制：

- 不承担底层 HTTP Server 实现。
- 不实现路由匹配算法。
- 不依赖具体 HTTP Runtime。
- 不允许将 Runtime 特有类型泄漏到公共 API。

### lithe-starter

开箱即用的装配模块。

职责：

- 提供统一的公共应用入口 Lithe。
- 提供 ApplicationBuilder。
- 装配 Router、Web（Handler、Middleware、ExceptionHandler 绑定）、JSON 与 HTTP Runtime。
- 提供 JDK HTTP Runtime 默认装配。
- 提供 Jackson 默认 JSON 装配。
- 提供显式、不可变的程序化配置入口。

限制：

- 默认实现必须可替换。
- 不允许隐藏不可预测的全局状态。
- 不允许通过隐式 ServiceLoader 发现核心 Runtime。

---

# 4. Module Dependency Rules

依赖方向必须保持单向。

推荐关系：

```text
lithe-common
    ↑
    ├── lithe-router
    ├── lithe-http-api
    ├── lithe-json
    └── lithe-core

lithe-web
    ├── lithe-router
    ├── lithe-http-api
    ├── lithe-json
    └── lithe-common

lithe-http-jdk
    └── lithe-http-api

lithe-json-jackson
    └── lithe-json

lithe-starter
    ├── lithe-core
    ├── lithe-web
    ├── lithe-router
    ├── lithe-http-api
    ├── lithe-http-jdk
    ├── lithe-json
    └── lithe-json-jackson
```

说明：

- lithe-router 只依赖 lithe-common。
- lithe-http-api 只依赖 lithe-common。
- lithe-json 只依赖 lithe-common。
- lithe-core 只依赖 lithe-common，未来集成 DI 时依赖 lithe-di；不依赖 web、router、json、http-api。
- HttpMethod 定义在 lithe-common，由 lithe-router 与 lithe-http-api 共用，避免两者互相依赖。
- lithe-web 可以依赖 router、http-api、json、common。
- lithe-http-jdk 只实现 HTTP SPI。
- lithe-json-jackson 只实现 JSON SPI。
- lithe-starter 负责组合具体实现与公共入口 Lithe。

禁止：

- lithe-core 依赖 lithe-http-jdk。
- lithe-core 依赖 lithe-json-jackson。
- lithe-router 依赖 lithe-web。
- lithe-http-api 依赖 lithe-http-jdk。
- lithe-json 依赖 Jackson。
- 模块之间循环依赖。

实际创建模块时，必须检查依赖图。没有第一阶段实际需求的模块不应提前创建空模块。

---

# 5. Public API and Internal Implementation

LITHE 必须区分公共 API 和内部实现。

## 5.1 Public API

公共 API 是使用者可以依赖的稳定契约。

应包括：

- 应用启动入口。
- Web 编程模型。
- 路由定义。
- HTTP SPI。
- JSON SPI。
- 配置接口。
- 生命周期接口。
- 必要的异常类型。

## 5.2 Internal Implementation

内部实现可以自由演进，但不得泄漏到公共 API。

例如：

- LinearRouter 的内部数据结构。
- JDK HttpServer 的具体实现。
- Jackson ObjectMapper。
- 内部请求分发算法。
- 线程执行器的内部实现。

## 5.3 Compatibility Policy

从 v0.1 开始关注公共 API 兼容性。

修改公共 API 前必须：

1. 检查是否破坏现有使用方式。
2. 说明修改原因。
3. 更新 API 文档。
4. 更新兼容性测试。
5. 创建或更新 ADR。
6. 获得项目负责人批准。

不得为了方便内部实现而随意修改公共接口。

---

# 6. Application Lifecycle

应用生命周期必须统一管理。

## 6.1 Lifecycle States

建议状态：

- NEW
- INITIALIZING
- INITIALIZED
- STARTING
- RUNNING
- STOPPING
- STOPPED
- FAILED

状态转换必须明确。

不允许：

- STOPPED 再次进入 RUNNING。
- FAILED 后继续正常提供请求。
- 多线程同时触发重复启动。
- 重复关闭导致资源二次释放。

## 6.2 Startup Sequence

建议启动顺序：

1. 验证配置。
2. 创建核心基础组件。
3. 注册和校验路由。
4. 构建 Middleware 链。
5. 初始化 JSON Provider。
6. 初始化 Web 组件。
7. 初始化 HTTP Runtime。
8. 启动 HTTP Server。
9. 将应用状态切换为 RUNNING。

启动过程任何阶段失败：

- 应用状态变为 FAILED。
- 清理已成功创建的资源。
- 按资源依赖顺序逆序释放。
- 保留原始异常作为根因。
- 不得伪装成启动成功。

## 6.3 Shutdown Sequence

关闭顺序正式确定为：

1. 停止接收新请求（HttpServer.stopAccepting）。
2. 等待在途请求完成（HttpServer.awaitDrained，带超时）。
3. 销毁业务与 Web 组件（按注册逆序，包含未来 Bean）。
4. 关闭 HTTP Server 与 Adapter 自有执行器（HttpServer.close）。
5. 释放剩余基础资源。

执行器归 HTTP Adapter 所有并由 Adapter 在 close() 中释放，Core 不直接管理 Adapter 内部线程池。

但必须遵循真实资源依赖关系。

例如：

如果某个业务 Bean 依赖数据库连接池，则必须先销毁该 Bean，再关闭连接池。

不能仅依赖模块名称或简单的固定顺序决定关闭。

关闭必须支持超时。

超过宽限期后，执行强制关闭策略（HttpServer.abort）。

关闭操作必须幂等。

---

# 7. Router Architecture

Router 是 LITHE 的核心基础设施之一。

## 7.1 Design Boundary

lithe-router 是纯路由匹配内核。

它只负责：

- 接收路由定义。
- 校验路由冲突。
- 构建路由表。
- 执行匹配。
- 返回匹配结果。

它不负责：

- Handler 执行。
- HTTP 响应。
- Middleware。
- ApplicationContext。
- DI。
- JSON 序列化。

## 7.2 Core Contracts

需要设计以下公共契约：

### RouteDefinition

包含：

- HTTP Method。
- Path Pattern。
- Route ID。

Route ID 用于 Web 层关联 Handler。

### RouteTableBuilder

负责：

- 添加路由。
- 校验定义。
- 检查冲突。
- 构建路由表。
- 冻结路由表。

### Router

负责：

- 匹配请求方法。
- 匹配请求路径。
- 返回不可变 MatchResult。

### MatchResult

匹配结果必须明确区分：

- MATCHED
- METHOD_NOT_ALLOWED
- NOT_FOUND

MATCHED 必须包含：

- routeId
- PathParams

METHOD_NOT_ALLOWED 必须包含允许的方法集合，用于生成 Allow Header。

非法路径不进入普通 MatchResult：

- Router 在路径语法和编码校验失败时抛出明确的 LitheRouterException（错误类型 INVALID_PATH）。
- 由 Web 层统一映射为 HTTP 400。
- 即使路径不存在，只要编码或语法非法，也返回 400，而不是 404。

校验顺序固定：

```text
Raw Path
   ↓
路径语法和编码校验
   ↓
路径匹配
   ↓
HTTP Method 匹配
   ↓
MatchResult
```

### PathParams

用于读取路径参数。

不得强制每次匹配都创建完整 Map。

内部可以采用紧凑数组、索引结构或其他高效形式，但公共 API 必须保持稳定。

## 7.3 Route Priority

Phase 1 支持：

- 静态路由。
- 命名路径变量。

优先级采用全序规则：

1. 从左到右逐段比较路径。
2. 第一个不同的段，静态段优先于动态段。
3. 路径结构相同则视为冲突。
4. 不允许依赖路由注册顺序决定匹配结果。

Phase 1 不支持 wildcard route。

例如：

```text
/users/me
/users/{id}
```

请求 `/users/me` 必须优先匹配静态路由。

## 7.4 Conflict Detection

以下两个定义属于冲突：

```text
/users/{id}
/users/{name}
```

因为它们的路径结构相同。

冲突范围限定在同一 HTTP Method 内；不同 Method 可以共享同一路径结构（例如 GET 与 POST）。

冲突必须在路由表构建阶段检测，不得等到请求到来才发现。

## 7.5 Path Semantics

以下规则必须严格执行：

### Trailing Slash

`/users` 与 `/users/` 是不同路径。

不自动忽略尾斜杠。

### Encoded Slash

拒绝 `%2F` 和 `%2f` 编码的路径分隔符。

返回 HTTP 400。

### Invalid Percent Encoding

非法百分号编码必须返回 HTTP 400。

### Raw Path

路由匹配必须基于原始路径语义。

不得直接使用已经解码的底层路径作为路由输入。

### Path Parameter Decoding

路径参数解码必须明确、统一。

不能先对整条路径解码，再进行路由分段。

必须防止编码后的分隔符改变路径结构。

### Pattern Rules

Phase 1 路径模式规则：

- 必须以 `/` 开头。
- 禁止空路径段和重复 `/`（如 `//`）。
- 变量格式为 `{name}`。
- 变量名必须唯一且符合标识符规则（`[A-Za-z_][A-Za-z0-9_]*`）。
- 不支持通配符。
- 不进行重复解码：`%252F` 只解码一次，不能变成路径分隔符。
- 非法 UTF-8 编码、非法百分号编码、编码斜杠（`%2F`/`%2f`）、空字节和控制字符返回 400（Router 抛出 INVALID_PATH 异常，由 Web 映射）。
- 不自动进行 `.` 或 `..` 路径归一化。
- 静态段按原始字符匹配，不先对整条路径解码。

路径校验发生在匹配之前，且优先于 404 / 405 判定。

## 7.6 HTTP Method Semantics

### 405 Method Not Allowed

路径存在，但方法不支持：

- 返回 METHOD_NOT_ALLOWED。
- 生成 405。
- 返回 Allow Header。
- Allow 必须包含该路径可用方法以及隐含的 HEAD、OPTIONS。

### HEAD

HEAD 可以回退匹配 GET。
显式注册的 HEAD 路由优先于 GET 回退。
禁止发送响应体。

### OPTIONS

对已知路由自动提供 OPTIONS 处理。
自动 OPTIONS 响应状态为 204。
Allow Header 包含可用方法以及隐含的 HEAD、OPTIONS。
显式注册的 OPTIONS 路由优先于自动处理。

## 7.7 Route Table Freeze

路由表必须在应用启动阶段构建完成并冻结。

冻结后：

- 不允许继续注册路由。
- 不允许修改已注册路由。
- 不允许修改内部匹配结构。
- 再次注册必须抛出明确异常。

运行期动态路由暂不纳入 Phase 1。

## 7.8 Router Implementation Strategy

当前使用 `TreeRouter`（segment trie）：共享静态前缀，仅沿请求路径逐段匹配，静态子节点优先于变量子节点；匹配优先级、HEAD 回退 GET、自动 OPTIONS 与 405 Allow 集合与公共契约保持一致。

公共 `Router` 接口允许未来替换为 Radix Tree 或其他更高效的匹配算法，且不能改变 `RouteDefinition`、`MatchResult`、`PathParams` 等公共契约。`LinearRouter` 保留作为参考实现与差分测试对照。

---

# 8. HTTP Runtime SPI

HTTP Runtime 必须与 Web 编程模型解耦。

## 8.1 Core Principle

LITHE 定义自己的 HTTP 请求和响应模型。

底层实现可以是：

- JDK HttpServer。
- Netty。
- 未来其他 HTTP Runtime。

业务代码不得依赖具体 Runtime。

## 8.2 HttpServerProvider

Provider 负责创建 HTTP Server。

契约方向：

```text
HttpServerProvider.create(HttpServerConfig config, HttpHandler handler) -> HttpServer
```

HttpHandler 定义在 lithe-http-api，由 lithe-web 提供桥接实现。HTTP Runtime 不认识 Handler、Middleware、Web Context。

Provider 必须由应用装配显式提供。

不使用 ServiceLoader 作为核心 Runtime 的隐式全局发现机制。

## 8.3 HttpServer

三阶段关闭契约：

```text
stopAccepting()
       ↓
awaitDrained(timeout)
       ↓
close()
```

并提供 abort() 作为强制终止能力。

至少需要支持：

- start()
- 实际监听端口获取。
- stopAccepting()
- awaitDrained(Duration)
- close()
- abort()
- 运行状态查询。

启动必须支持端口 0。
端口 0 启动后，必须能够获取系统实际分配的端口。
执行器由 HTTP Adapter 所有，并在 close() 中释放。

## 8.4 HttpRequest

传输无关请求模型至少需要：

- HTTP Method。
- Raw Request Target。
- Raw Path。
- Raw Query。
- 多值 Headers。
- Request Body。
- Content Length（如可用）。
- Remote Address（如可用）。

不得暴露：

- HttpExchange。
- Netty Channel。
- 其他底层 Runtime 类型。

### Raw Request Target

必须保留原始 request-target 信息。

JDK HttpServer Adapter 应使用：

- getRequestURI().getRawPath()
- getRequestURI().getRawQuery()

不得用 getPath() 的解码结果直接作为 Router 输入。

## 8.5 HttpResponse

传输无关响应模型至少需要：

- Status Code。
- 多值 Headers。
- Body。
- 提交状态。
- 写入或流式响应能力。
- 中止连接能力（abort），用于响应已提交后出现内部异常时断开连接。

响应一旦提交：

- 不得再修改 Status。
- 不得再修改 Headers。
- 不得再次提交。
- 不得尝试发送第二份错误响应。

## 8.6 Header

Header 必须支持多值。

不得简单地把 Header 定义成 Map<String, String>。

Header 名称大小写不敏感。

Header 值的顺序应在需要时得到保留。

## 8.7 Request Body

默认一次性读取。

必须明确：

- 是否已读取。
- 是否允许重复读取。
- 超过最大 Body Size 时如何处理。
- 读取异常如何传播。

超出配置的 Body Size 时返回 413 Payload Too Large。

第一阶段不强制实现复杂的多次读取或自动缓存。

## 8.8 Response Body

必须为未来流式响应保留能力。

但第一阶段可以先支持稳定的字节响应。

流式响应必须明确：

- 资源释放责任。
- 写入异常处理。
- 客户端断开连接时的处理。
- 响应提交时机。

## 8.9 Runtime Shutdown

关闭契约固定为：

1. stopAccepting()：停止接收新连接或新请求。
2. awaitDrained(timeout)：等待在途请求，超时返回未排空。
3. close()：强制结束剩余请求并关闭 Runtime 资源与 Adapter 执行器；幂等。
4. abort()：立即终止在途请求并释放资源；强制关闭路径使用。

Core 不直接管理 Adapter 内部线程池。
必须避免 Runtime 关闭后继续接受请求。

## 8.10 Runtime Capability Differences

JDK HttpServer 与 Netty 的能力不完全一致。

SPI 不得假装所有底层 Runtime 能力完全相同。

可以提供能力描述或可选扩展接口。

公共基础能力必须稳定，特定实现的高级能力必须明确标记为可选。

Phase 1 只要求：

- 明文 HTTP。
- HTTP/1.1。
- 基础请求和响应。
- 请求体大小限制。
- 基础 Runtime 关闭超时配置。
- 优雅关闭。

HTTPS、HTTP/2、WebSocket 暂不属于 Phase 1 必须实现的功能。

## 8.11 Thread Execution Model

默认采用 Virtual Threads。

具体线程执行策略由 Runtime Adapter 管理，执行器由 Adapter 所有并在 close() 中释放。

不得在公共 API 中暴露特定执行器实现类型。

不得将请求处理与 Runtime 生命周期混为一谈。

Phase 1 只实现：

- 请求体大小限制。
- 基础 Runtime 关闭超时。
- 基础资源释放保障。

Phase 1 不实现完整请求级 Deadline、业务线程强制中断、多级并发限流与自适应排队策略。

---

# 9. Web Programming Model

LITHE 必须拥有自己的 Web 编程模型。

不能只是把底层 HTTP API 包装成另一层名称。

## 9.1 Design Goals

- 简单。
- 明确。
- 易测试。
- 不依赖具体 HTTP Runtime。
- 便于 AI 理解和生成代码。
- 不强迫用户理解内部路由算法。

## 9.2 Request and Response Context

Web 层上下文必须拆分为：

- request()
- response()

不得使用一个不断膨胀的全能 Context 对象。

Request Context 负责：

- Method。
- Path。
- Query Parameters。
- Path Parameters。
- Headers。
- Body。
- Remote Address。

Response Context 负责：

- Status。
- Headers。
- Body。
- Cookie（后续扩展）。
- 提交状态。

响应首次提交后，禁止修改 Status 和 Headers。

请求 Body 默认一次性读取。

## 9.3 Handler

Handler 是 Web 执行的基本单元。

必须明确：

- 输入上下文。
- 输出结果或响应写入方式。
- 异常传播。
- 异步或流式行为的边界。

Phase 1 优先使用简单的阻塞式 Handler 模型。

## 9.4 Middleware

Middleware 用于横切逻辑。

例如：

- Logging。
- Timing。
- CORS。
- Authentication（未来）。
- Request ID。
- Metrics。

Middleware 链必须在启动阶段编译。

执行顺序必须可预测。

### Next Contract

next 不得调用两次。

必须检测重复调用并产生明确异常。

不得允许一次请求被重复执行。

### Middleware Ordering

排序规则必须在 API 中明确。

如果支持 Order，必须定义：

- 默认值。
- 相同 Order 的稳定性。
- 注册顺序与执行顺序的关系。

## 9.5 Exception Handling

Web 层必须提供集中异常处理机制。

异常处理器执行顺序必须明确：

- 按最具体异常类型优先匹配。
- 同一匹配优先级下按注册顺序执行。
- 异常处理器自身抛出的异常由框架默认错误处理兜底。
- 异常处理不能破坏底层资源清理。

响应未提交时，转换为统一 JSON 错误响应：

```json
{
  "status": 404,
  "code": "NOT_FOUND",
  "message": "Resource not found"
}
```

Phase 1 默认状态映射：

- 400：请求格式或路径非法。
- 404：路由不存在。
- 405：方法不允许，必须包含 Allow Header。
- 413：请求体超限。
- 500：未处理的内部异常。

错误响应由 Web 层统一生成。
不得向客户端泄露内部异常堆栈。

响应已经提交时：

- 不允许尝试第二次响应。
- 只能记录异常。
- 必要时通过 HttpResponse.abort() 断开连接。

---

# 10. JSON SPI

JSON 必须独立于具体实现。

## 10.1 Core Contract

lithe-json 定义 JSON Provider。

应支持：

- 序列化。
- 反序列化。
- Type。
- 泛型类型。
- JSON 配置。
- 异常转换。

## 10.2 Generic Type Support

公共 API 必须支持：

- java.lang.reflect.Type

或等效 TypeRef 机制。

不能只支持 Class。

否则无法正确支持：

```java
List<User>
Map<String, User>
```

## 10.3 Implementation Isolation

Phase 1 使用 Jackson Adapter。

但 Jackson 类型不得进入公共 API。

不得要求用户在业务代码中直接操作 ObjectMapper。

## 10.4 Input Limits

必须支持输入大小限制。

非法 JSON、超限 JSON、类型转换失败必须产生明确异常。

Phase 1 支持完整字节编解码。

暂不强制流式 JSON。

---

# 11. Dependency Injection — Future Phase

DI 是 LITHE 未来的核心能力之一，但不属于 Phase 1 必须实现范围。

Phase 1 不应构建半成品 DI。

但生命周期与模块设计不能阻碍后续接入。

## 11.1 DI Design Principles

- Constructor Injection 优先。
- 字段注入不作为推荐方案。
- 不依赖全局静态容器。
- 不滥用 Service Locator。
- 显式依赖优先。
- 支持可测试性。
- 容器生命周期明确。
- 初始化阶段完成依赖图分析。

## 11.2 BeanDefinition

未来 BeanDefinition 必须能够表达：

- Bean 类型。
- Bean 名称。
- Qualifier。
- 泛型 Type。
- 构造器或工厂方法。
- 依赖信息。
- dependsOn。
- 初始化回调。
- 销毁回调。
- Scope。
- Lazy。
- 排序信息。

不能仅使用 Class -> Object 的映射作为 DI 架构。

## 11.3 BeanFactory

未来需要支持：

- 按类型获取。
- 按名称获取。
- Qualifier。
- 集合注入。
- Map 注入。
- Optional。
- Provider 延迟依赖。
- 泛型类型匹配。

## 11.4 Circular Dependency

普通依赖图中的循环依赖必须在初始化阶段检测。

不得默认通过字段注入或半初始化对象掩盖循环依赖。

Provider 延迟依赖可以作为显式延迟边，打破普通依赖图环。

## 11.5 Scope and Initialization

Singleton 默认预实例化。

Lazy 必须显式声明。

容器进入初始化完成状态后冻结 Definition。

并发 Bean 创建必须保证线程安全。

不能出现同一个 Singleton 被重复创建。

## 11.6 Failure Handling

初始化失败时：

- 容器进入 FAILED。
- 已成功创建的资源按依赖逆序销毁。
- 保留原始异常。
- 不允许继续正常获取 Bean。

STOPPED 或 FAILED 状态下调用 getBean 必须有明确失败行为。

## 11.7 Module Boundary

未来 lithe-di 只负责 DI。

ApplicationContext 的生命周期编排由 core 负责。

ApplicationContext 持有 BeanFactory。

业务代码不应为了获取依赖而到处传递 ApplicationContext。

lithe-di 依赖 lithe-common。

lithe-core 依赖 lithe-di。

---

# 12. Configuration

未来统一配置系统必须具备清晰的优先级和来源：

1. 默认值。
2. 配置文件。
3. 环境变量。
4. 系统属性。
5. 显式代码配置。

必须明确优先级，且文档与实现一致。

Phase 1 只支持显式、不可变的程序化配置，例如：

```java
HttpServerConfig config = HttpServerConfig.builder()
    .port(8080)
    .maxRequestBodySize(10 * 1024 * 1024)
    .build();
```

Phase 1 不读取配置文件、环境变量和系统属性。

各模块不得在内部隐式调用 System.getenv() 或 System.getProperty()。

要求：

- 配置可验证。
- 启动时检查非法值。
- 错误信息明确说明非法字段。
- 敏感值不得直接输出到日志。
- 配置对象不可变。
- 不允许到处散布硬编码默认值。

文件、环境变量与系统属性等配置来源由后续统一配置系统负责。

---

# 13. Error Model

lithe-common 定义基础 LitheException。

各模块定义自己的异常子类型。

例如：

- LitheRouterException
- LitheHttpException
- LitheJsonException
- LitheWebException

错误状态映射由 Web 层集中负责。

不得让底层模块直接决定最终 HTTP 错误页面。

必须保留异常原因链。

不得吞掉底层异常。

响应已提交后出现异常，禁止再生成第二份 JSON 错误响应。

---

# 14. Context Propagation

Phase 1 不创建独立 lithe-context 模块。

如果确实需要请求上下文传播，应先放在 lithe-web 或 lithe-http-api 中有明确边界的位置。

优先显式传递参数。

如果后续必须支持 ThreadLocal：

- 必须定义清理机制。
- 必须使用 finally 清理。
- 必须防止线程复用造成上下文污染。
- 必须明确 Virtual Threads 下的行为。
- 必须支持异常退出。

Java 21 Preview ScopedValue 不作为基础依赖。

---

# 15. Maven Build Architecture

## 15.1 Root POM

根 POM 负责：

- 模块聚合。
- 公共插件版本。
- 编译配置。
- 测试配置。
- 代码质量配置。
- Enforcer。
- Java 21 编译要求。

## 15.2 BOM

lithe-bom 独立管理依赖版本。

BOM 不应继承一个会导致父子循环导入的根 POM。

推荐：

- 根 POM 负责聚合和父级插件配置。
- lithe-bom 独立管理 dependencyManagement。
- 根 POM 导入 BOM。
- 子模块继承根 POM。

必须避免 BOM 与根 POM 的父子关系形成循环。

## 15.3 Maven Enforcer

必须配置：

- Java 21 要求。
- Maven 版本要求。
- 禁止重复依赖版本冲突。
- 禁止不符合规则的依赖。
- 必要的依赖收敛检查。

## 15.4 Dependency Analysis

需要使用 Maven Dependency Plugin 等工具检查：

- 未使用依赖。
- 缺失的直接依赖。
- 不合理的传递依赖。
- 模块依赖边界。

不得通过大量 optional 或 exclusion 掩盖错误依赖结构。

---

# 16. Architecture Testing

架构规则必须由自动化测试保护。

使用 ArchUnit。

必须验证：

1. lithe-common 不依赖其他 LITHE 模块。
2. lithe-router 不依赖 lithe-web。
3. lithe-router 不依赖 HTTP Runtime。
4. lithe-http-api 不依赖具体 HTTP 实现。
5. lithe-json 不依赖 Jackson。
6. lithe-core 不依赖 lithe-http-jdk。
7. lithe-core 不依赖 lithe-json-jackson。
8. 模块间不存在循环依赖。
9. 公共 API 不暴露底层实现类型。

架构测试必须纳入 Maven 构建。

不允许只在文档中写规则而没有自动化验证。

---

# 17. Testing Strategy

测试必须覆盖正常路径和失败路径。

## 17.1 Unit Tests

每个模块独立测试。

重点：

- Router。
- HTTP API Adapter。
- JSON Adapter。
- Middleware。
- Exception Handling。
- Lifecycle。

## 17.2 Integration Tests

必须覆盖：

- 启动 HTTP Server。
- 使用端口 0。
- 获取实际端口。
- 发送真实 HTTP 请求。
- 路由匹配。
- Path Parameter。
- Query Parameter。
- Header。
- JSON 请求与响应。
- 404。
- 405。
- HEAD。
- OPTIONS。
- 400 非法编码。
- 413 Body Too Large。
- Graceful Shutdown。

## 17.3 Concurrency Tests

至少验证：

- 并发请求。
- Middleware 并发安全。
- Router 并发匹配。
- 应用重复启动保护。
- 重复关闭保护。
- 请求执行期间关闭应用。

## 17.4 Failure Tests

必须覆盖：

- 启动失败。
- Runtime 创建失败。
- 路由冲突。
- Middleware 重复调用 next。
- Body 读取异常。
- JSON 解码异常。
- 响应提交后异常。
- Shutdown 超时。
- 底层客户端断开连接。

## 17.5 Performance Tests

性能测试必须记录：

- 测试环境。
- JDK 版本。
- CPU。
- 内存。
- 请求模型。
- 并发量。
- Throughput。
- Latency。
- p50。
- p95。
- p99。

不得用单次简单测试宣称 LITHE 性能优于 Spring Boot。

性能比较必须确保测试条件一致。

---

# 18. Observability

第一阶段至少为后续可观测性留出明确扩展点。

设计时考虑：

- Request ID。
- 请求耗时。
- HTTP Status。
- 错误日志。
- Runtime 状态。
- 启动和关闭日志。

不要在 Phase 1 为 Metrics、Tracing 建设过度复杂的系统。

日志 API 不应依赖具体日志实现。

---

# 19. Security Baseline

Security 的完整功能属于未来阶段。

但 Phase 1 必须遵守基本安全要求：

- 不泄露敏感配置。
- 限制 Request Body Size。
- 明确请求解析错误。
- 拒绝非法路径编码。
- 正确处理 Header。
- 避免路径规范化差异导致路由绕过。
- 不把用户输入直接拼接进日志而不做必要处理。

未来 Security 模块不得破坏现有 Web 和 HTTP 公共 API。

---

# 20. AOT and Future Optimization

AOT 属于未来能力。

第一阶段不实现完整 AOT。

但架构应避免不必要的运行时魔法。

未来可以考虑：

- 编译期 Bean Definition。
- 编译期路由生成。
- 配置元数据生成。
- Native Image 支持。
- 减少启动时反射。

不能因为预想 AOT 而提前引入复杂代码生成系统。

---

# 21. Architecture Decision Records

每个重要架构决策必须记录 ADR。

ADR 至少包含：

- 标题。
- 状态。
- 背景。
- 决策。
- 考虑过的替代方案。
- 决策原因。
- 后果。
- 相关模块。

建议目录：

```text
docs/
  architecture/
    overview.md
    module-boundaries.md
    public-api.md
  adr/
    0001-java-21-baseline.md
    0002-router-boundary.md
    0003-http-runtime-spi.md
    0004-json-spi.md
    0005-blocking-model.md
```

已确认决策不能由实现者自行推翻。

如果发现必须修改的原因，应先提交 ADR 变更提案。

---

# 22. Development Phases

## Phase 0 — Repository Foundation

目标：建立可靠工程基础。

必须完成：

- Maven 根工程。
- 独立 BOM（lithe-bom）。
- 最小 lithe-common（LitheException、HttpMethod 及对应单元测试）。
- Java 21 编译配置。
- Maven Enforcer。
- JUnit 5。
- ArchUnit（初期验证基础包规则，Phase 1 模块出现后逐步补全模块边界规则）。
- 基础代码规范。
- ADR 目录。
- 文档目录。
- CI 构建基础。

Phase 0 只创建上述模块，不允许创建没有实际用途的空模块或占位模块。
不得为了让 ArchUnit 有地方运行而提前创建大量空模块。

验收：

- mvn clean verify 成功。
- Java 版本检查有效。
- 依赖规则生效。
- 架构测试能够执行。
- BOM 正确工作。
- 无模块依赖循环。

## Phase 1 — Web Kernel

目标：建立可真实运行的基础 Web 框架。

必须完成：

### 1. lithe-common

- LitheException。
- 基础异常约定。

### 2. lithe-router

- RouteDefinition。
- RouteTableBuilder。
- Router。
- MatchResult。
- PathParams。
- LinearRouter。
- 路由冲突检查。
- 冻结机制。
- 路径语义。
- HTTP Method 处理。

### 3. lithe-http-api

- HttpServerProvider。
- HttpServer。
- HttpRequest。
- HttpResponse。
- Header。
- Body。
- 配置契约。
- 提交状态。
- 优雅关闭契约。

### 4. lithe-http-jdk

- JDK HTTP Server Adapter。
- Raw Request Target 保留。
- Virtual Thread 执行模型。
- 真实 HTTP 集成测试。
- 端口 0。
- 优雅关闭。

### 5. lithe-json

- JSON SPI。
- Type 支持。
- JSON 异常。
- 输入限制。

### 6. lithe-json-jackson

- Jackson Adapter。
- 序列化。
- 反序列化。
- 泛型类型测试。

### 7. lithe-web

- Handler。
- RequestContext。
- ResponseContext。
- Middleware。
- ExceptionHandler。
- Router 与 Handler 绑定。
- HTTP 请求分发流程。

### 8. lithe-core

- 应用状态机（ApplicationState）。
- 生命周期参与者与组件抽象（ApplicationComponent、LifecycleParticipant）。
- 启动与关闭编排（含超时与强制关闭）。
- 组件逆序清理与资源释放协调。
- 配置验证。
- 未来 DI 容器作为生命周期参与者的接入点。

Core 不依赖 Web、Router、JSON 与具体 HTTP Runtime。

### 9. lithe-starter

- 统一公共入口 Lithe 与 ApplicationBuilder。
- Router 装配。
- Web 装配（Handler、Middleware、ExceptionHandler、默认错误响应）。
- 默认 JDK Runtime 装配。
- 默认 Jackson 装配。
- 显式、不可变的程序化配置装配。

## Phase 1 Acceptance Criteria

必须同时满足：

- 完整 Maven 构建成功。
- 全部单元测试通过。
- 全部集成测试通过。
- ArchUnit 测试通过。
- 可以真实启动 HTTP Server。
- 可以通过 HTTP 客户端访问路由。
- 能正确处理 Path Parameter。
- 能正确处理 Query Parameter。
- 能正确处理 JSON。
- 能正确返回 404。
- 能正确返回 405 和 Allow。
- HEAD 不发送响应体。
- OPTIONS 正常工作。
- 非法百分号编码返回 400。
- 编码斜杠返回 400。
- 超大请求体返回 413。
- Middleware 链按定义顺序执行。
- next 重复调用会被拒绝。
- 响应提交后不能再次修改状态或 Header。
- 应用可以优雅关闭。
- 关闭后不再接受新请求。
- 无底层 Runtime 类型泄漏到公共 API。
- 默认错误响应为统一 JSON 格式（status/code/message）。
- 自动 OPTIONS 返回 204 且 Allow 包含可用方法与隐含 HEAD、OPTIONS。
- 显式 HEAD 路由优先于 GET 回退。

没有实际执行的测试不得标记为通过。

---

# 23. Future Roadmap

建议后续阶段：

| Phase | Scope |
|---|---|
| Phase 2 | DI Container |
| Phase 3 | Configuration Enhancement and Validation |
| Phase 4 | Security |
| Phase 5 | Database / Data Access |
| Phase 6 | Metrics / Tracing / Observability |
| Phase 7 | AOT / Native Image |
| Phase 8 | Advanced Runtime and Performance |

该路线图仅用于规划，不代表现在必须提前实现。

---

# 24. Implementation Rules for AI Agents

DeepSeek 作为主要实现执行者，必须遵守以下规则。

## 24.1 Architecture Authority

本文件是当前架构基线。

已确认决策不得擅自修改。

如果发现设计问题：

1. 描述具体问题。
2. 说明影响。
3. 提出替代方案。
4. 提供迁移成本。
5. 等待项目负责人批准。

## 24.2 No Silent Architecture Changes

不得擅自：

- 修改模块边界。
- 改变依赖方向。
- 引入新的全局容器。
- 改变 Router 语义。
- 改变 HTTP SPI。
- 让公共 API 暴露第三方实现类型。
- 删除已确认的测试场景。

## 24.3 No Fake Implementation

禁止：

- 使用 TODO 冒充完成。
- 使用空方法冒充实现。
- 使用 UnsupportedOperationException 冒充已实现功能。
- 仅编译通过就声称功能完成。
- 编造测试通过结果。
- 删除失败测试以使构建通过。
- 使用伪代码冒充生产实现。

## 24.4 Small and Verifiable Changes

每次实施应当：

1. 明确目标。
2. 列出修改文件。
3. 完成实现。
4. 执行相关测试。
5. 执行完整构建。
6. 报告实际结果。
7. 说明未完成事项。

## 24.5 API First

先确定公共接口，再实现内部实现。

不得在没有接口契约的情况下先写大量实现代码。

公共 API 必须包含：

- 方法签名。
- 参数含义。
- 返回值含义。
- 异常行为。
- 生命周期约束。
- 线程安全约定。
- 可空性约定。

## 24.6 Testing Evidence

每次报告测试结果时，必须提供：

- 执行命令。
- 执行模块。
- 测试数量。
- 成功数量。
- 失败数量。
- 跳过数量。
- 失败原因。
- 未测试范围。

没有真实执行记录，不得宣称通过。

---

# 25. Final Architecture Rules

以下是 LITHE 当前不可擅自修改的核心决策摘要。

1. Java 21 LTS 是最低基线。
2. LITHE 不兼容 Spring。
3. 阻塞式 API + Virtual Threads 是默认编程模型。
4. Router 是纯匹配内核。
5. Router 在启动阶段构建并冻结。
6. Phase 1 不支持 wildcard route。
7. `/users` 与 `/users/` 不相同。
8. `%2F` 和非法百分号编码返回 400。
9. 静态路由优先动态路由。
10. 同一 Method 下结构相同但变量名不同的路由属于冲突。
11. 不支持的方法返回 405 和 Allow。
12. HEAD 回退 GET，但禁止响应体。
13. OPTIONS 自动处理。
14. HTTP SPI 使用传输无关的请求和响应模型。
15. 必须保留 Raw Request Target。
16. Provider 显式注入。
17. 不通过 ServiceLoader 隐式发现核心 Runtime。
18. 支持端口 0 和实际端口获取。
19. HTTP 响应提交后不能修改状态和 Header。
20. JSON SPI 支持泛型 Type。
21. Jackson 类型不得进入公共 API。
22. Phase 1 不实现完整 DI。
23. DI 未来必须支持依赖图，而不是简单 Class -> Object 查找。
24. Constructor Injection 优先。
25. 普通循环依赖在初始化阶段检测。
26. Provider 延迟依赖可以打破依赖图环。
27. Singleton 默认预实例化，Lazy 显式。
28. 关闭顺序遵循真实资源依赖。
29. lithe-context 第一阶段不独立建模块。
30. lithe-common 定义基础 LitheException。
31. 每个模块定义自己的异常子类型。
32. 公共 API 和内部实现严格分离。
33. ADR 记录重大决策。
34. ArchUnit 自动验证架构边界。
35. Phase 0 不创建空模块。
36. 不为未来功能过度设计。
37. 不允许虚构实现或测试结果。
38. Core 只管理状态机、生命周期参与者与资源清理；Starter 负责组件装配；公共入口 Lithe 只存在于 lithe-starter。
39. HttpHandler 定义在 lithe-http-api，lithe-web 提供桥接实现；HTTP Runtime 不认识 Web Handler、Middleware 与 Web Context。
40. HttpMethod 定义在 lithe-common，由 lithe-router 与 lithe-http-api 共用。
41. HTTP 关闭采用 stopAccepting → awaitDrained → close 三阶段，并提供 abort 强制终止；执行器归 HTTP Adapter 所有并在 close() 中释放。
42. Router 路径语法和编码校验失败抛出 LitheRouterException（INVALID_PATH），由 Web 映射为 400；校验顺序为 路径校验 → 路径匹配 → Method 匹配。
43. 路由优先级按段从左到右比较，首个不同段静态优先；同 Method 同结构冲突；不依赖注册顺序。
44. Phase 1 不实现请求级 Deadline、业务线程强制中断、多级并发限流与自适应排队；只保留请求体大小限制与基础关闭超时。
45. Phase 1 只支持显式不可变程序化配置，不读取配置文件、环境变量和系统属性，禁止模块内部隐式读取。
46. Phase 0 只创建根工程、lithe-bom、最小 lithe-common 与基础构建测试约束，不创建其他空模块。
47. 默认错误响应统一为 JSON {status, code, message}；Phase 1 状态映射为 400、404、405、413、500。
48. 异常处理按最具体异常类型优先，同优先级按注册顺序；处理器自身异常由默认错误处理兜底；响应提交后不得二次响应。
49. 自动 OPTIONS 返回 204 且 Allow 包含可用方法与隐含 HEAD、OPTIONS；显式 HEAD/OPTIONS 路由优先。
50. Phase 1 路径模式规则：以 / 开头、禁止空段与重复 /、变量 {name} 且标识符唯一、无通配符、单次解码（%252F 不变成分隔符）、非法 UTF-8/百分号编码/编码斜杠/空字节/控制字符返回 400、不做 . 或 .. 归一化。
51. 架构讨论到此冻结；后续仅在出现循环依赖、公共 API 无法实现既定功能、无法解决的生命周期问题、已确认规则冲突或测试证明设计不可行时重新开启。

---

# 26. Immediate Instruction

当前阶段不是立即生成所有代码。

请先基于本文件完成以下工作：

**第一步：规范审查**

逐章检查：

- 是否存在模块依赖矛盾。
- 是否存在公共 API 契约缺失。
- 是否存在生命周期矛盾。
- 是否存在路由语义歧义。
- 是否存在 HTTP SPI 不可实现的要求。
- 是否存在测试无法验证的要求。
- 是否存在过度设计。
- 是否存在遗漏的生产级关键问题。

**第二步：输出 API Contract**

为 Phase 0 和 Phase 1 列出完整的公共 API 契约：

- 类型名称。
- 所属模块。
- 职责。
- 方法签名。
- 参数。
- 返回值。
- 异常。
- 生命周期。
- 线程安全要求。

不要只给接口名称，必须给出足以让实现者准确编码的契约。

**第三步：输出实施计划**

按模块列出：

- 实施顺序。
- 依赖关系。
- 修改文件。
- 单元测试。
- 集成测试。
- 验收标准。
- 风险点。

**第四步：等待负责人审核**

在完成规范审查、API Contract 和实施计划之前：

- 不要生成完整项目代码。
- 不要擅自创建 Maven 工程。
- 不要修改已经冻结的架构决策。
- 不要自行认定存在的设计问题可以直接改动。

最终交付必须是一套内部一致、可实现、可测试、可维护的 LITHE Framework 架构方案。

**LITHE 的目标不是重新包装现有 Java Web 技术，而是建立一套长期稳定、真正属于自己的 Java Web Foundation。**
## LITHE Data v2.0 Guides

- [Behavior guide](docs/architecture/data-behavior-guide.md)
- [Known limitations](docs/architecture/data-known-limitations.md)
- [JMH benchmark results](benchmarks/lithe-data-jmh/RESULTS.md)

