package io.lithe.security;

import java.util.Map;

/** JWT signing and verification SPI. */
public interface JwtService {

  /**
   * Issues a signed token for the subject with additional claims under the configured issuer/TTL.
   */
  String issue(String subject, Map<String, Object> claims) throws LitheSecurityException;

  /** Verifies token signature, issuer and expiry and returns immutable claims. */
  JwtClaims verify(String token) throws LitheSecurityException;
}
