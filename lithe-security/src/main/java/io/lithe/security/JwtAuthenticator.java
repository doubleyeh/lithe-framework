package io.lithe.security;

import io.lithe.web.RequestContext;
import java.util.Objects;
import java.util.Optional;

/** Authenticator resolving Bearer JWT tokens into a Principal. */
public final class JwtAuthenticator implements Authenticator {

  private final JwtService jwtService;

  public JwtAuthenticator(JwtService jwtService) {
    this.jwtService = Objects.requireNonNull(jwtService, "jwtService");
  }

  @Override
  public Optional<Principal> authenticate(RequestContext request) {
    String header = request.header("Authorization");
    if (header == null || header.isBlank()) {
      return Optional.empty();
    }
    if (!header.regionMatches(true, 0, "Bearer ", 0, 7)) {
      return Optional.empty();
    }
    String token = header.substring(7).trim();
    if (token.isEmpty()) {
      throw new LitheSecurityException(
          LitheSecurityException.Reason.INVALID_TOKEN, "Bearer token is empty");
    }
    JwtClaims claims = jwtService.verify(token);
    return Optional.of(new Principal(claims.subject(), java.util.Set.copyOf(claims.authorities())));
  }
}
