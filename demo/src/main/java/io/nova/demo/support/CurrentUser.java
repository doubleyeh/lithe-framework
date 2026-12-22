package io.nova.demo.support;

import java.util.List;

/** 当前请求的登录态，由认证中间件写入、请求结束后清理。 */
public final class CurrentUser {

  private record State(Long userId, Long tenantId, String username, boolean superUser,
                       List<String> permCodes, String token) {}

  private static final ThreadLocal<State> CURRENT = new ThreadLocal<>();

  private CurrentUser() {}

  public static void set(Long userId, Long tenantId, String username, boolean superUser,
                         List<String> permCodes, String token) {
    CURRENT.set(new State(userId, tenantId, username, superUser, List.copyOf(permCodes), token));
  }

  public static void clear() {
    CURRENT.remove();
  }

  public static boolean present() {
    return CURRENT.get() != null;
  }

  public static Long userId() {
    return require().userId();
  }

  public static Long tenantId() {
    return require().tenantId();
  }

  public static String username() {
    return require().username();
  }

  public static boolean superUser() {
    return require().superUser();
  }

  public static boolean hasPermission(String code) {
    State state = CURRENT.get();
    if (state == null) {
      return false;
    }
    return state.superUser() || state.permCodes().contains(code);
  }

  public static String token() {
    return require().token();
  }

  private static State require() {
    State state = CURRENT.get();
    if (state == null) {
      throw new IllegalStateException("no authenticated user in current request");
    }
    return state;
  }
}
