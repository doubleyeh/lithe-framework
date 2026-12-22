package io.nova.demo.middleware;

/** 路径 -> 权限码映射，与 mini-mall 控制器的 @SaCheckPermission 一致。 */
public final class RequiredPermissions {

  private RequiredPermissions() {}

  public static String required(String method, String path) {
    if (path.startsWith("/system/users")) {
      return users(method, path);
    }
    if (path.startsWith("/system/roles")) {
      return roles(method, path);
    }
    if (path.startsWith("/system/menus")) {
      return switch (method) {
        case "GET" -> "system:menu:list";
        case "POST" -> "system:menu:create";
        case "PUT" -> "system:menu:update";
        case "DELETE" -> "system:menu:delete";
        default -> null;
      };
    }
    if (path.startsWith("/system/depts")) {
      return switch (method) {
        case "GET" -> "system:dept:list";
        case "POST" -> "system:dept:create";
        case "PUT" -> "system:dept:update";
        case "DELETE" -> "system:dept:delete";
        default -> null;
      };
    }
    if (path.startsWith("/system/tenants")) {
      return tenants(method, path);
    }
    if (path.startsWith("/system/packages")) {
      return switch (method) {
        case "GET" -> "system:package:list";
        case "POST" -> "system:package:create";
        case "PUT", "DELETE" -> "system:package:update";
        default -> null;
      };
    }
    if (path.startsWith("/system/dicts/values/")) {
      return null; // 只读下拉项：仅要求登录
    }
    if (path.startsWith("/system/dicts")) {
      return switch (method) {
        case "GET" -> "system:dict:list";
        case "POST" -> "system:dict:create";
        case "PUT" -> "system:dict:update";
        case "DELETE" -> "system:dict:delete";
        default -> null;
      };
    }
    if (path.startsWith("/system/oper-logs")) {
      return "system:operlog:list";
    }
    return null;
  }

  private static String users(String method, String path) {
    String rest = path.substring("/system/users".length());
    if (rest.isEmpty() || "/".equals(rest)) {
      return switch (method) {
        case "GET" -> "system:user:list";
        case "POST" -> "system:user:create";
        default -> null;
      };
    }
    if (rest.endsWith("/status")) {
      return "system:user:status";
    }
    if (rest.endsWith("/password/reset")) {
      return "system:user:reset-password";
    }
    if (rest.endsWith("/unlock")) {
      return "system:user:unlock";
    }
    return switch (method) {
      case "GET" -> "system:user:query";
      case "PUT" -> "system:user:update";
      case "DELETE" -> "system:user:delete";
      default -> null;
    };
  }

  private static String roles(String method, String path) {
    String rest = path.substring("/system/roles".length());
    if (rest.isEmpty() || "/".equals(rest)) {
      return switch (method) {
        case "GET" -> "system:role:list";
        case "POST" -> "system:role:create";
        default -> null;
      };
    }
    if (rest.endsWith("/status")) {
      return "system:role:status";
    }
    if (rest.endsWith("/menus/grantable") || rest.endsWith("/menus")) {
      return "system:role:grant";
    }
    return switch (method) {
      case "PUT" -> "system:role:update";
      case "DELETE" -> "system:role:delete";
      default -> null;
    };
  }

  private static String tenants(String method, String path) {
    String rest = path.substring("/system/tenants".length());
    if (rest.isEmpty() || "/".equals(rest)) {
      return switch (method) {
        case "GET" -> "system:tenant:list";
        case "POST" -> "system:tenant:create";
        default -> null;
      };
    }
    if (rest.endsWith("/status")) {
      return "system:tenant:status";
    }
    if (rest.endsWith("/package") || rest.endsWith("/package-changes")) {
      return "system:tenant:package";
    }
    if (rest.endsWith("/expire-time")) {
      return "system:tenant:expire";
    }
    if (rest.endsWith("/close")) {
      return "system:tenant:close";
    }
    return "system:tenant:list";
  }
}
