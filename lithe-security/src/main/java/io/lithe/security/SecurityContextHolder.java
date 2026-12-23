package io.lithe.security;

/** Thread-local request security context holder; middleware always clears in finally. */
public final class SecurityContextHolder {

  private static final ThreadLocal<SecurityContext> CURRENT = new ThreadLocal<>();

  private SecurityContextHolder() {}

  /** Returns the current request context or anonymous when unset. */
  public static SecurityContext current() {
    SecurityContext context = CURRENT.get();
    return context == null ? SecurityContext.anonymous() : context;
  }

  static void set(SecurityContext context) {
    CURRENT.set(context);
  }

  static void clear() {
    CURRENT.remove();
  }
}
