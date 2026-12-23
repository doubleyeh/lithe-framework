package io.lithe.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.config.Config;
import io.lithe.config.ConfigSources;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SecurityApiTest {

  @Test
  void bindsSecurityConfigFromConfiguration() {
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "lithe.security.cors-allowed-origins",
                        "https://a.example, https://b.example",
                        "lithe.security.cors-allow-credentials",
                        "true",
                        "lithe.security.csrf-enabled",
                        "true",
                        "lithe.security.cors-allowed-headers",
                        "X-One, X-Two")))
            .build();
    SecurityConfig security = config.bind(SecurityConfig.class, "lithe.security");
    assertTrue(security.securityHeaders());
    assertEquals(List.of("https://a.example", "https://b.example"), security.corsAllowedOrigins());
    assertTrue(security.corsAllowCredentials());
    assertTrue(security.csrfEnabled());
    assertEquals(List.of("X-One", "X-Two"), security.corsAllowedHeaders());
    assertEquals("X-CSRF-Token", security.csrfHeaderName());
    assertEquals("XSRF-TOKEN", security.csrfCookieName());
    assertEquals(
        List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"),
        security.corsAllowedMethods());
  }

  @Test
  void validatesSecurityConfigAndContextTypes() {
    assertThrows(
        IllegalArgumentException.class,
        () -> SecurityConfig.builder().corsAllowedOrigins("*").corsAllowCredentials(true).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> SecurityConfig.builder().corsAllowedOrigins("ftp://invalid").build());
    assertThrows(IllegalArgumentException.class, () -> new Principal(" ", Set.of()));
    SecurityConfig defaults = SecurityConfig.defaults();
    assertTrue(defaults.securityHeaders());
    assertFalse(defaults.csrfEnabled());
    assertTrue(defaults.corsAllowedOrigins().isEmpty());

    Principal principal = new Principal("alice", Set.of("ROLE_USER", "ROLE_ADMIN"));
    SecurityContext authenticated = SecurityContext.authenticated(principal);
    assertTrue(authenticated.isAuthenticated());
    assertEquals("alice", authenticated.name());
    assertTrue(authenticated.hasAuthority("ROLE_ADMIN"));
    assertFalse(authenticated.hasAuthority("ROLE_OTHER"));
    assertFalse(SecurityContext.anonymous().isAuthenticated());
    assertTrue(SecurityContext.anonymous().principal().isEmpty());
  }
}
