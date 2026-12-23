# demo 工程目标与进度（模型切换交接文档）

## 一句话目标

在 `nova-framework/demo/` 下，用**本仓库自研的 nova 框架**（不使用 Spring）重写 `d:/work/mini_mall` 的用户权限角色脚手架（RBAC + 多租户），作为一个**独立 pom** 工程，保证 **Web 无损切换**（HTTP 接口契约与 mini-mall 完全一致）且**数据库不做任何变化**（直接复用存量 MySQL 库表与数据）。

## 硬性约束

1. **只能用 nova 框架**：`nova-starter` / `nova-di` / `nova-web`+`nova-router` / `nova-data-*` / `nova-security` / `nova-config` / `nova-aot`。不使用 Spring、MyBatis、Sa-Token。
2. **独立 pom**：`demo/pom.xml` 不加入 nova 父工程 reactor；依赖 `io.nova:*:0.1.0-SNAPSHOT`（已安装在 `e:/maven_repository`）。
3. **数据库不变**：连接 `127.0.0.1:3306/minimall_dev`（dev: root/123456，白名单内）。不新增表、不改字段、不写迁移脚本。存量表结构见 `d:/work/mini_mall/api/src/main/resources/db/migration/V1__init_schema.sql`。
4. **Web 无损切换**：前端 `d:/work/mini_mall/web/src` 不改一行代码即可切到本 demo。要求：
   - 路由、HTTP 方法、查询参数名、路径参数名与 mini-mall 控制器完全一致
   - 响应体 `{code, message, data}`（成功 code=0，data 为 null 时不输出该字段）
   - 分页体 `{total, list}`
   - **所有 Long 序列化为字符串**（雪花 ID 精度问题），前端 `Id = string`
   - 状态码：未登录 401、无权限 403、限流 429，其余业务失败 HTTP 200 + 业务码

## 范围（已与用户确认）

- 范围：`完整 sys 模块` —— 用户/角色/菜单/权限 CRUD + 登录鉴权 + 多租户 + 操作日志 + 权限缓存与限流
- 持久层：本地 MySQL（复用存量库）
- 工程结构：独立 pom

前端实际调用的接口（需覆盖）：
`/auth/*`、`/system/users/*`、`/system/roles/*`、`/system/menus/*`、`/system/depts/*`、`/system/tenants/*`、`/system/packages/*`、`/system/dicts/*`、`/system/oper-logs/*`、`/system/wx-pay-configs/*`、`/system/task-run-logs/*`。
优先级：auth + users + roles + menus + 权限 + 租户 + 套餐 + 部门 + 字典 + 操作日志；wx-pay / task-log 为次要。

## 已确认的关键技术事实

### nova 框架
- 启动：`AotRegistry.load()` + `Nova.create().httpServerConfig(...).aot(registry).jsonCodec(...).use(middleware).build()`，见 `nova-starter/src/test/.../StarterAotIntegrationTest.java`
- Web 注解：`io.nova.aot` 的 `@Controller("/base")`、`@Route(method=HttpMethod.GET, path="/x")`、参数 `@PathParam/@QueryParam/@Header/@Body`；`@Component` 生成 bean
- AOT 处理器：`nova-aot-processor` 在编译期生成 beans.index / routes.index；需在 demo pom 的 `annotationProcessorPaths` 配置
- DI：构造器注入，外部对象可通过 `ApplicationBuilder.bean(BeanDefinition.builder(X.class).creator(f -> instance).build())` 注册，供 `@Component` 构造器注入
- 数据：`NovaData.builder(dataSource).loadGeneratedMetadata(...).build()`；`dataAccess().query(sql, rowMapper, params)`；`ResultRow` 提供 `getLong/getString/getInteger/getLocalDateTime/...`
- 数据源：`MySqlDataSources.create(jdbcUrl, user, password)`
- 安全：`HmacJwtService` + `JwtConfig.builder().secret(...).issuer(...).defaultTtl(...)`；`JwtClaims.claims()` 取 claim；`Pbkdf2PasswordEncoder`（不满足 BCrypt 兼容，故用 jBCrypt）
- 配置：`Config.builder().addSource(ConfigSources.propertiesFile(path)).addSource(ConfigSources.environment()).build()`；`config.getRequired/get/...`
- **JSON 配置**：`JsonConfig.builder().writeLongAsString().serializer(LocalDateTime.class, ...).serializer(LocalDate.class, ...)` 配合 `JacksonJsonCodec` 即可满足 mini-mall 契约（Long→String、日期格式 `yyyy-MM-dd HH:mm:ss`）；`DemoApplication.httpJsonCodec()` 提供 HTTP 响应 codec，`JwtTokens` 仍使用默认 `JsonConfig`（Long 保持数字，避免 JWT `iat/exp` 变字符串）。
- **事务限定符**：`DemoApplication` 将 `DataAccess` 注册为具名 bean `"primary"`，`@Transactional(dataSource = "primary", ...)` 的代理会按限定符解析该数据源。

### mini-mall 脚手架
- 库：`minimall_dev`，账号 root/123456；`sys_user.password` 是 BCrypt(cost 10)，必须原样校验（demo 依赖 `org.mindrot:jbcrypt:0.4`，已缓存）
- 核心表：`tenant`、`sys_package`、`sys_package_menu`、`sys_dept`、`sys_user`、`sys_role`、`sys_role_dept`、`sys_menu`、`sys_user_role`、`sys_role_menu`、`sys_dict_type`、`sys_dict_data`、`sys_oper_log`
- 超管种子：tenant_code=platform / admin / admin123（is_super=1，must_change_password=1）
- 权限模型：`sys_user.is_super=1` 短路全量权限；否则按 `sys_user_role -> sys_role_menu -> sys_menu.perm_code` 取并集；租户套餐 `sys_package_menu` 限制授权候选集
- 统一响应：`com.minimall.common.ApiResponse`（`@JsonInclude(NON_NULL)`）、`PageResult`、`ErrorCode`
- 控制器契约：`AuthController(/auth)`、`SysUserController(/system/users)`、`SysRoleController(/system/roles)`、`SysMenuController(/system/menus)` 等，详见各控制器源码

## 已完成（当前状态：可编译、可运行、端到端测试通过）

- [x] 摸清 nova 框架 API 与 mini_mall 脚手架
- [x] 独立 pom：`demo/pom.xml`（AOT 处理器 + jBCrypt）
- [x] `common/`：ApiResponse / ErrorCode / BusinessException / PageResult（code=0、data 为 null 时省略）
- [x] `support/`：DemoConfig / CurrentUser / Ids / Passwords(BCrypt) / JwtTokens（HTTP JSON 由 `DemoApplication.httpJsonCodec()` 基于 `JsonConfig` 构建）
- [x] `data/`：Entities 映射 + SqlRepo（全部存量表 SQL，无迁移脚本）+ OperLogRecord
- [x] `dto/`：与前端字段一致的 DTO 集合
- [x] `service/`：Auth / Permission(缓存+限流) / User(数据权限) / Role / Menu / Dept / Tenant / Package / Dict / OperLog / Audit
- [x] `controller/`：9 个控制器（方法签名保留，供 Routes 复用）
- [x] `middleware/`：异常映射、认证(JWT+黑名单)、权限码校验、限流、操作日志
- [x] `Routes.java`：手动注册全部路由（**关键**：见下方坑点）
- [x] `DemoApplication.java` + `demo.properties`
- [x] 测试：`DemoApplicationTest` 16 个端到端用例 + `SupportUnitTest` 8 个纯逻辑用例，共 24 个，全部通过

## 关键坑点（后续务必注意）

1. **AOT 的 @QueryParam 一律必填**：前端 axios 会省略值为 null 的查询参数，直接导致 `missing required parameter`。
   解决：控制器只作为普通 bean（`@Component`），路由在 `Routes.java` 手动注册，
   从 `RequestContext.queryParam()` 读取可选参数（返回 null）。**不要改回 @Controller/@Route**。
2. **JWT 必须用标准 JsonCodec**：HTTP 响应 codec 启用了 `writeLongAsString()`，若用于 JWT 会导致 `iat/exp` 变成字符串而校验失败。
   解决：`JwtTokens` 使用默认 `JsonConfig` 的 `JacksonJsonCodec`，HTTP 响应才用 `DemoApplication.httpJsonCodec()`。
3. **存量库密码已变更**：`platform/admin/admin123` 不可用；可用的演示账号是 `demo / shopadmin / Demo@123456`（见 `mini_mall/doc/minimall_dev.sql`）。
4. 测试用 `System.setProperty("demo.server-port","0")` 随机端口；构建/测试命令：
   `mvn -Dmaven.repo.local=e:/maven_repository -f demo/pom.xml test`
5. Long→String 已实现；中文/日期格式与 mini-mall 一致。
   - 打包：`mvn package` 产出 fat jar（16M，含 MySQL 驱动/Jackson），`java -jar target/nova-rbac-demo-1.0.0-SNAPSHOT.jar` 可直接启动（默认 8081，依赖本地 MySQL 可达）；瘦 jar 184K。
   - 配置：`src/main/resources/demo.properties`（已打进 jar）；运行目录下的同名文件可覆盖，env / -D 优先级更高。
   - 实测内存：启动后 WorkingSet 约 81MB，若干请求后约 85MB；Private 约 350MB（含 JVM 保留地址），G1 堆 256MB 中实际使用约 23MB，Metaspace 约 14MB。
6. `Routes.Api.ok` 对 `ApiResponse` 幂等：控制器已返回 ApiResponse，路由不得再包一层（曾因此产生嵌套 data）。
7. 访问令牌带随机 `jti`，避免同一秒登录生成相同 token 导致登出黑名单误伤。
8. 登录 IP 限流阈值可用 `demo.login-limit-per-minute` 配置（测试里调高）。
9. mini-mall 原有 86 个测试类 / 683 个 @Test，大量为商城业务；本 demo 仅覆盖 RBAC 脚手架。

## 框架侧新增（P0 1/2/3 已实现）

- 配置自动发现：`nova-config` 增加 `ConfigSources.classpathProperties`、占位符 `${key:default}` 解析；`nova-config-yaml` 增加 `classpath()`；`nova-starter` 的 `NovaConfig` 自动加载 `application.properties|yml` + `application-{profile}` + 外部文件 + env/-D。demo 配置已改名为 `src/main/resources/application.properties`，`DemoApplication` 不再手写配置装配。
- 编译期校验（零反射）：新增 `nova-validation`（@NotBlank/@NotNull/@Size/@Pattern/@Min/@Max/@Valid）与 `nova-validation-processor`；AOT 路由对 `@Valid` 参数直接生成 `XxxValidator.validate(...)` 静态调用。demo 的 LoginRequest/UserSaveRequest/RoleCreateRequest/MenuSaveRequest 已接入，校验失败映射 40003。
- multipart：`nova-http-api` 新增 `HttpPart`，`nova-web` 新增 `MultipartParser` 与 `RequestContext.parts()/part(name)`，支持字段与文件（二进制安全）。
- 测试：框架全量 BUILD SUCCESS；demo 25 个用例通过；新模块测试：ConfigBootstrapTest(3)、NovaConfigTest(3)、ValidationProcessorTest(2)、MultipartParserTest(2)。

## 未覆盖（需后续补充才能 100% 无损）

- `/system/wx-pay-configs/*`（微信支付配置，平台级）
- `/system/task-run-logs/*`（定时任务执行历史与手动触发）
- `/system/tenants/{id}/close`、`close/cancel`、`data-export`（租户注销/导出）
- `/system/oper-logs/export`（日志导出）
以上均不属于"用户权限角色"核心脚手架；当前前端这些页面切换后会报 404。

## 重要提醒（给后续模型）

1. 不要写任何 DB 迁移脚本，不要改表结构；所有 SQL 只读/写存量表。
2. 所有 Long 必须序列化为字符串，否则前端切换后 ID 比较失败。
3. 登录密码校验必须用 BCrypt（jBCrypt），不能用 nova 的 PBKDF2 替换，否则存量账号全部登录失败。
4. 权限码格式 `模块:资源:操作`（如 `system:user:list`），与 `sys_menu.perm_code` 一致。
5. 业务异常用 `BusinessException(ErrorCode)`，由中间件统一映射；401/403/429 必须设置真实 HTTP 状态码。
6. 构建命令：`mvn -f d:/work/nova-framework/demo/pom.xml test`（maven 使用 `e:/maven_repository`）。
