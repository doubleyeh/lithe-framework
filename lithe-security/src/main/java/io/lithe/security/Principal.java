package io.lithe.security;

import java.util.Objects;
import java.util.Set;

/** Authenticated principal with name and granted authorities. */
public record Principal(String name, Set<String> authorities) {

  public Principal {
    Objects.requireNonNull(name, "name");
    if (name.isBlank()) {
      throw new IllegalArgumentException("principal name must not be blank");
    }
    authorities = Set.copyOf(Objects.requireNonNull(authorities, "authorities"));
  }

  public boolean hasAuthority(String authority) {
    return authorities.contains(Objects.requireNonNull(authority, "authority"));
  }
}
