package io.nova.demo;

import io.nova.aot.AotRegistry;
import io.nova.config.Config;
import io.nova.config.ConfigSources;
import io.nova.config.ConfigSourcePriority;
import io.nova.data.DataAccess;
import io.nova.data.dialect.mysql.MySqlDataSources;
import io.nova.data.starter.NovaData;
import io.nova.di.BeanDefinition;
import io.nova.http.HttpServerConfig;
import io.nova.json.JsonCodec;
import io.nova.json.JsonConfig;
import io.nova.json.jackson.JacksonJsonCodec;
import io.nova.starter.Application;
import io.nova.starter.ApplicationBuilder;
import io.nova.starter.Nova;
import io.nova.demo.middleware.ApiExceptionMiddleware;
import io.nova.demo.middleware.AuditMiddleware;
import io.nova.demo.middleware.AuthMiddleware;
import io.nova.demo.middleware.PermissionMiddleware;
import io.nova.demo.middleware.RateLimitMiddleware;
import io.nova.demo.service.AuditService;
import io.nova.demo.service.AuthService;
import io.nova.demo.service.PermissionService;
import io.nova.demo.support.DemoConfig;
import io.nova.demo.support.JwtTokens;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import io.nova.web.Middleware;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

/** demo 启动入口：组装 nova 框架与 RBAC 脚手架，复用 mini-mall 存量库。 */
public final class DemoApplication {

  public static void main(String[] args) {
    Application app = build();
    Runtime.getRuntime().addShutdownHook(new Thread(app::stop));
    app.start();
    System.out.println("nova-rbac-demo started on port " + app.port());
  }

  /** 构建应用（测试也可复用）。 */
  public static Application build() {
    Config novaConfig = io.nova.starter.NovaConfig.load();
    DemoConfig demoConfig = DemoConfig.from(novaConfig);
    JsonCodec codec = httpJsonCodec();

    NovaData data = NovaData.create(
        MySqlDataSources.create(demoConfig.jdbcUrl(), demoConfig.jdbcUser(),
            demoConfig.jdbcPassword()));
    data.dataAccess().queryForLong("SELECT COUNT(*) FROM sys_user");

    JwtTokens tokens = new JwtTokens(demoConfig,
        new io.nova.json.jackson.JacksonJsonCodec(io.nova.json.JsonConfig.builder().build()));
    AotRegistry registry = AotRegistry.load();

    HttpServerConfig serverConfig = HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(demoConfig.serverPort())
        .shutdownTimeout(Duration.ofSeconds(3))
        .build();

    ApplicationBuilder builder = Nova.create()
        .config(novaConfig)
        .jsonCodec(codec)
        .httpServerConfig(serverConfig)
        .bean(BeanDefinition.builder(DemoConfig.class).creator(f -> demoConfig).build())
        .bean(BeanDefinition.builder(NovaData.class).creator(f -> data).build())
        // 具名注册 DataAccess，@Transactional(dataSource = "primary") 可据此限定数据源。
        .bean(BeanDefinition.builder(DataAccess.class).name("primary")
            .qualifier("primary").creator(f -> data.dataAccess()).build())
        .bean(BeanDefinition.builder(JwtTokens.class).creator(f -> tokens).build())
        .bean(BeanDefinition.builder(ApiExceptionMiddleware.class)
            .creator(f -> new ApiExceptionMiddleware(f.getBean(AuditService.class))).build())
        .bean(BeanDefinition.builder(AuthMiddleware.class)
            .creator(f -> new AuthMiddleware(f.getBean(JwtTokens.class), f.getBean(
                io.nova.demo.data.SqlRepo.class), f.getBean(AuthService.class),
                f.getBean(PermissionService.class))).build())
        .bean(BeanDefinition.builder(PermissionMiddleware.class)
            .creator(f -> new PermissionMiddleware()).build())
        .bean(BeanDefinition.builder(RateLimitMiddleware.class)
            .creator(f -> new RateLimitMiddleware(f.getBean(PermissionService.class),
                f.getBean(DemoConfig.class))).build())
        .bean(BeanDefinition.builder(AuditMiddleware.class)
            .creator(f -> new AuditMiddleware(f.getBean(AuditService.class))).build())
        .aot(registry);

    Application[] holder = new Application[1];
    builder
        .use(delegate(ApiExceptionMiddleware.class, holder))
        .use(delegate(AuthMiddleware.class, holder))
        .use(delegate(PermissionMiddleware.class, holder))
        .use(delegate(RateLimitMiddleware.class, holder))
        .use(delegate(AuditMiddleware.class, holder));

    Routes.register(builder, () -> holder[0].context().beanFactory());
    holder[0] = builder.build();
    return holder[0];
  }

  /** HTTP 响应 JSON：Long 序列化为字符串，时间格式与 mini-mall 对齐。 */
  static JsonCodec httpJsonCodec() {
    DateTimeFormatter dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    DateTimeFormatter date = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    return new JacksonJsonCodec(
        JsonConfig.builder()
            .writeLongAsString()
            .serializer(LocalDateTime.class, value -> value.format(dateTime))
            .serializer(LocalDate.class, value -> value.format(date))
            .build());
  }

  private static Middleware delegate(Class<? extends Middleware> type, Application[] holder) {
    return (request, response, next) ->
        holder[0].context().beanFactory().getBean(type).apply(request, response, next);
  }


}
