package io.lithe.security;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Immutable per-request security context. */
public final class SecurityContext {

  private static final SecurityContext ANONYMOUS = new SecurityContext(null);

  private final Principal principal;

  private SecurityContext(Principal principal) {
    this.principal = principal;
  }

  public static SecurityContext anonymous() {
    return ANONYMOUS;
  }

  public static SecurityContext authenticated(Principal principal) {
    return new SecurityContext(Objects.requireNonNull(principal, "principal"));
  }

  public boolean isAuthenticated() {
    return principal != null;
  }

  public Optional<Principal> principal() {
    return Optional.ofNullable(principal);
  }

  public String name() {
    return principal == null ? null : principal.name();
  }

  public Set<String> authorities() {
    return principal == null ? Set.of() : principal.authorities();
  }

  public boolean hasAuthority(String authority) {
    Objects.requireNonNull(authority, "authority");
    return principal != null && principal.hasAuthority(authority);
  }
}
