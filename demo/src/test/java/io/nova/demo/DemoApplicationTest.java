package io.nova.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.demo.support.JwtTokens;
import io.nova.demo.support.WebJsonCodec;
import io.nova.starter.Application;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 端到端测试：每个用例独立登录，覆盖契约、鉴权、业务查询与令牌流程。 */
class DemoApplicationTest {

  private static Application app;
  private static HttpClient client;
  private static WebJsonCodec codec;
  private static int port;

  @BeforeAll
  static void start() {
    System.setProperty("demo.server-port", "0");
    System.setProperty("demo.login-limit-per-minute", "1000");
    app = DemoApplication.build();
    app.start();
    port = app.port();
    client = HttpClient.newHttpClient();
    codec = new WebJsonCodec();
  }

  @AfterAll
  static void stop() {
    if (app != null) {
      app.stop();
    }
  }

  @Test
  void loginReturnsCompatibleEnvelopeWithStringIds() throws Exception {
    String body = post("/auth/login",
        "{\"tenantCode\":\"demo\",\"username\":\"shopadmin\",\"password\":\"Demo@123456\"}", null);
    assertTrue(body.contains("\"code\":0"), body);
    assertTrue(body.contains("\"userId\":\""), body);
    assertTrue(body.contains("\"tenantId\":\""), body);
    assertTrue(body.contains("\"mustChangePassword\":false"), body);
    assertTrue(body.contains("\"refreshToken\""), body);
    assertTrue(body.contains("\"menuTree\""), body);
    assertTrue(body.contains("\"permCodes\""), body);
  }

  @Test
  void loginRejectsUnknownUser() throws Exception {
    String body = post("/auth/login",
        "{\"tenantCode\":\"demo\",\"username\":\"no-such-user\",\"password\":\"x\"}", null);
    assertTrue(body.contains("40001"), body);
  }

  @Test
  void loginRejectsUnknownTenant() throws Exception {
    String body = post("/auth/login",
        "{\"tenantCode\":\"no-such-tenant\",\"username\":\"shopadmin\",\"password\":\"x\"}", null);
    assertTrue(body.contains("40001"), body);
  }

  @Test
  void captchaReturnsDataUrl() throws Exception {
    String body = get("/auth/captcha", null);
    assertTrue(body.contains("\"code\":0"), body);
    assertTrue(body.contains("data:image/png;base64,"), body);
    assertTrue(body.contains("\"captchaId\""), body);
  }

  @Test
  void requestWithoutTokenIsUnauthorized() throws Exception {
    HttpResponse<String> response = getRaw("/system/users", null);
    assertEquals(401, response.statusCode(), response.body());
    assertTrue(response.body().contains("40100"), response.body());
  }

  @Test
  void invalidTokenIsUnauthorized() throws Exception {
    HttpResponse<String> response = getRaw("/system/users", "Bearer not-a-jwt");
    assertEquals(401, response.statusCode(), response.body());
    assertTrue(response.body().contains("40100"), response.body());
  }

  @Test
  void permissionDeniedForTenantUserOnPlatformMenu() throws Exception {
    HttpResponse<String> response = getRaw("/system/menus/tree", token());
    assertEquals(403, response.statusCode(), response.body());
    assertTrue(response.body().contains("40300"), response.body());
  }

  @Test
  void tenantUserCanReadOwnData() throws Exception {
    String token = token();
    checkRead(token, "/auth/permissions", "\"menuTree\"");
    checkRead(token, "/system/users?pageNo=1&pageSize=10", "\"list\"");
    checkRead(token, "/system/roles?pageNo=1&pageSize=10", "\"list\"");
    checkRead(token, "/system/depts/tree", "\"deptName\"");
    checkRead(token, "/system/dicts/values/sys_common_status", "\"label\"");
  }

  @Test
  void refreshRotatesTokens() throws Exception {
    String login = post("/auth/login",
        "{\"tenantCode\":\"demo\",\"username\":\"shopadmin\",\"password\":\"Demo@123456\"}", null);
    String refreshToken = extract(login, "refreshToken");
    String oldAccess = extract(login, "token");

    String body = post("/auth/refresh", "{\"refreshToken\":\"" + refreshToken + "\"}", null);
    assertTrue(body.contains("\"code\":0"), body);
    assertNotEquals(refreshToken, extract(body, "refreshToken"));
    assertTrue(body.contains("\"expiresIn\":\"1800\""), body);
  }

  @Test
  void logoutBlacklistsAccessToken() throws Exception {
    String token = token();
    HttpResponse<String> logout = postRaw("/auth/logout", "", token);
    assertEquals(200, logout.statusCode(), logout.body());
    HttpResponse<String> after = getRaw("/auth/permissions", token);
    assertEquals(401, after.statusCode(), after.body());
  }

  @Test
  void superTokenCanReadPlatformApis() throws Exception {
    JwtTokens jwt = app.context().beanFactory().getBean(JwtTokens.class);
    String superToken = jwt.issueAccess(1L, 1L, "admin", true);
    checkRead(superToken, "/system/menus/tree", "\"menuName\"");
    checkRead(superToken, "/system/packages?pageNo=1&pageSize=10", "\"list\"");
    checkRead(superToken, "/system/tenants?pageNo=1&pageSize=10", "\"list\"");
    checkRead(superToken, "/system/dicts/types?pageNo=1&pageSize=10", "\"list\"");
    checkRead(superToken, "/system/oper-logs?pageNo=1&pageSize=10", "\"list\"");
  }

  @Test
  void validationFailureUsesUnifiedEnvelope() throws Exception {
    String body = post("/auth/login", "{}", null);
    assertTrue(body.contains("\"code\":40003"), body);
    assertFalse(body.contains("\"data\""), body);
  }


  @Test
  void refreshRejectsAccessToken() throws Exception {
    String body = post("/auth/refresh", "{\"refreshToken\":\"" + token() + "\"}", null);
    assertTrue(body.contains("40100") || body.contains("50001"), body);
  }

  @Test
  void missingBearerPrefixIsUnauthorized() throws Exception {
    HttpResponse<String> response = getRaw("/system/users", token());
    assertEquals(200, response.statusCode(), response.body());
    HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/system/users"))
        .header("Authorization", token()).GET().build();
    HttpResponse<String> noPrefix = client.send(req, HttpResponse.BodyHandlers.ofString());
    assertEquals(401, noPrefix.statusCode(), noPrefix.body());
  }

  @Test
  void tenantUserCannotReadPlatformPackages() throws Exception {
    HttpResponse<String> response = getRaw("/system/packages", token());
    assertEquals(403, response.statusCode(), response.body());
  }

  @Test
  void tamperedTokenIsUnauthorized() throws Exception {
    String t = token();
    String tampered = t.substring(0, t.length() - 2) + "xx";
    HttpResponse<String> response = getRaw("/auth/permissions", tampered);
    assertEquals(401, response.statusCode(), response.body());
  }


  @Test
  void compileTimeValidationReturns40003() throws Exception {
    String body = post("/auth/login",
        "{\"tenantCode\":\"\",\"username\":\"shopadmin\",\"password\":\"x\"}", null);
    assertTrue(body.contains("40003"), body);
    assertTrue(body.contains("租户编码不能为空"), body);
  }

  private static String token() throws Exception {
    String login = post("/auth/login",
        "{\"tenantCode\":\"demo\",\"username\":\"shopadmin\",\"password\":\"Demo@123456\"}", null);
    return extract(login, "token");
  }

  private static void checkRead(String token, String path, String marker) throws Exception {
    HttpResponse<String> response = getRaw(path, token);
    assertEquals(200, response.statusCode(), path + " -> " + response.body());
    assertTrue(response.body().contains(marker), path + " -> " + response.body());
  }

  private static HttpResponse<String> getRaw(String path, String token) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    if (token != null) {
      builder.header("Authorization", token.startsWith("Bearer ") ? token : "Bearer " + token);
    }
    return client.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
  }

  private static HttpResponse<String> postRaw(String path, String body, String token) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      builder.header("Authorization", "Bearer " + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String get(String path, String token) throws Exception {
    return getRaw(path, token).body();
  }

  private static String post(String path, String body, String token) throws Exception {
    return postRaw(path, body, token).body();
  }

  private static String extract(String json, String key) {
    String marker = "\"" + key + "\":\"";
    int start = json.indexOf(marker);
    if (start < 0) {
      throw new IllegalArgumentException("missing " + key + " in " + json);
    }
    int from = start + marker.length();
    return json.substring(from, json.indexOf('"', from));
  }
}
