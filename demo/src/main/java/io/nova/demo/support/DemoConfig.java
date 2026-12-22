package io.nova.demo.support;

import io.nova.config.Config;

/** demo 运行配置，全部来自 demo.properties / 环境变量 / JVM 参数。 */
public record DemoConfig(
    String jdbcUrl,
    String jdbcUser,
    String jdbcPassword,
    String jwtSecret,
    long accessTtlSeconds,
    long refreshTtlSeconds,
    long permissionCacheTtlSeconds,
    int permissionRefreshLimitPerMinute,
    int loginLimitPerMinute,
    int serverPort,
    String secretMasterKey,
    int tenantPurgeAfterDays) {

  public static DemoConfig from(Config config) {
    return new DemoConfig(
        config.getRequired("demo.jdbc-url"),
        config.get("demo.jdbc-user", "root"),
        config.get("demo.jdbc-password", "123456"),
        config.get("demo.jwt-secret", "nova-rbac-demo-secret-change-me-please"),
        config.getLong("demo.access-ttl-seconds", 1800),
        config.getLong("demo.refresh-ttl-seconds", 604800),
        config.getLong("demo.permission-cache-ttl-seconds", 7200),
        config.getInt("demo.permission-refresh-limit-per-minute", 30),
        config.getInt("demo.login-limit-per-minute", 10),
        config.getInt("demo.server-port", 8081),
        config.get("demo.secret-master-key", ""),
        config.getInt("demo.tenant-purge-after-days", 90));
  }
}
