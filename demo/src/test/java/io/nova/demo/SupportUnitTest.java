package io.nova.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.demo.data.Entities.SysMenu;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.middleware.RequiredPermissions;
import io.nova.demo.support.Passwords;
import io.nova.demo.service.PermissionService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 不依赖数据库的纯逻辑测试。 */
class SupportUnitTest {

  @Test
  void longValuesAreSerializedAsStrings() {
    String json = new String(DemoApplication.httpJsonCodec().encode(new Ids(1L, 2L)),
        StandardCharsets.UTF_8);
    assertTrue(json.contains("\"id\":\"1\""), json);
    assertTrue(json.contains("\"boxed\":\"2\""), json);
  }

  @Test
  void httpJsonCodecFormatsDatesLikeMiniMall() {
    String json = new String(
        DemoApplication.httpJsonCodec().encode(new Dates(
            java.time.LocalDateTime.of(2026, 12, 22, 17, 25, 8),
            java.time.LocalDate.of(2026, 12, 22))),
        StandardCharsets.UTF_8);
    assertTrue(json.contains("\"at\":\"2026-12-22 17:25:08\""), json);
    assertTrue(json.contains("\"day\":\"2026-12-22\""), json);
  }

  @Test
  void passwordHashingIsBcryptCompatible() {
    String hash = Passwords.encode("Demo@123456");
    assertTrue(hash.startsWith("$2a$"));
    assertTrue(Passwords.matches("Demo@123456", hash));
    assertFalse(Passwords.matches("wrong", hash));
    assertFalse(Passwords.matches("Demo@123456", "not-a-hash"));
  }

  @Test
  void permissionsMapMatchesMiniMall() {
    assertEquals("system:user:list", RequiredPermissions.required("GET", "/system/users"));
    assertEquals("system:user:query", RequiredPermissions.required("GET", "/system/users/12"));
    assertEquals("system:user:status", RequiredPermissions.required("PUT", "/system/users/12/status"));
    assertEquals("system:role:grant", RequiredPermissions.required("PUT", "/system/roles/12/menus"));
    assertEquals("system:menu:list", RequiredPermissions.required("GET", "/system/menus/tree"));
    assertEquals("system:dept:create", RequiredPermissions.required("POST", "/system/depts"));
    assertEquals("system:tenant:package", RequiredPermissions.required("PUT", "/system/tenants/1/package"));
    assertEquals("system:operlog:list", RequiredPermissions.required("GET", "/system/oper-logs"));
    assertEquals(null, RequiredPermissions.required("GET", "/system/dicts/values/sys_common_status"));
  }

  @Test
  void menuTreeIsBuiltFromFlatRows() {
    List<SysMenu> menus = List.of(
        new SysMenu(1, 0, "系统管理", 1, "/system", null, null, 0, 1, 1),
        new SysMenu(2, 1, "用户管理", 2, "user", null, null, 0, 1, 1),
        new SysMenu(11, 2, "用户列表", 3, null, "system:user:list", null, 0, 1, 1));
    List<MenuTreeNode> tree = PermissionService.menuTreeOf(menus);
    assertEquals(1, tree.size());
    MenuTreeNode root = tree.get(0);
    assertEquals("系统管理", root.menuName());
    assertEquals(1, root.children().size());
    assertEquals("用户管理", root.children().get(0).menuName());
    assertEquals("system:user:list", root.children().get(0).children().get(0).permCode());
  }


  @Test
  void apiResponseOmitsNullData() throws Exception {
    String json = new String(DemoApplication.httpJsonCodec().encode(
        io.nova.demo.common.ApiResponse.ok()), StandardCharsets.UTF_8);
    assertFalse(json.contains("data"), json);
    assertTrue(json.contains("\"code\":0"), json);
  }

  @Test
  void dateTimeUsesMiniMallFormat() throws Exception {
    String json = new String(DemoApplication.httpJsonCodec().encode(
        new Times(java.time.LocalDateTime.of(2026, 12, 18, 9, 5, 7))),
        StandardCharsets.UTF_8);
    assertTrue(json.contains("2026-12-18 09:05:07"), json);
  }

  @Test
  void transactionalProxyResolvesNamedDataAccessQualifier() throws Exception {
    io.nova.aot.AotRegistry registry = io.nova.aot.AotRegistry.load();
    io.nova.di.BeanDefinition<?> definition =
        registry.beanDefinitions().stream()
            .filter(d -> d.beanType() == io.nova.demo.service.AuthService.class)
            .findFirst()
            .orElseThrow();
    java.util.List<String> lookups = new java.util.ArrayList<>();
    io.nova.di.BeanFactory factory =
        (io.nova.di.BeanFactory)
            java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {io.nova.di.BeanFactory.class},
                (p, m, a) -> {
                  if (m.getName().equals("getBean") && a != null && a.length > 0) {
                    lookups.add(
                        ((Class<?>) a[0]).getSimpleName()
                            + (a.length > 1 ? ":" + a[1] : ""));
                  }
                  return null;
                });
    Object bean = definition.creator().create(factory);
    assertEquals("AuthService_NovaTxProxy", bean.getClass().getSimpleName());
    assertTrue(
        lookups.contains("DataAccess:primary"),
        "transactional proxy must resolve the named DataAccess: " + lookups);
  }

  @Test
  void randomPasswordIsUsable() {
    String raw = Passwords.random();
    assertEquals(16, raw.length());
    assertTrue(Passwords.matches(raw, Passwords.encode(raw)));
  }

  @Test
  void morePermissionMappings() {
    assertEquals("system:user:reset-password",
        RequiredPermissions.required("POST", "/system/users/1/password/reset"));
    assertEquals("system:user:unlock", RequiredPermissions.required("POST", "/system/users/1/unlock"));
    assertEquals("system:role:list", RequiredPermissions.required("GET", "/system/roles"));
    assertEquals("system:dict:delete", RequiredPermissions.required("DELETE", "/system/dicts/data/1"));
    assertEquals("system:tenant:expire", RequiredPermissions.required("PUT", "/system/tenants/1/expire-time"));
  }

  private record Times(java.time.LocalDateTime time) {}

  private record Ids(long id, Long boxed) {}

  private record Dates(java.time.LocalDateTime at, java.time.LocalDate day) {}
}
