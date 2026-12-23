package io.lithe.security;

/** Password hashing SPI. Implementations must be thread-safe and use salted adaptive hashing. */
public interface PasswordEncoder {

  /** Encodes a raw password into a self-describing hash string. */
  String encode(CharSequence rawPassword);

  /** Constant-time verification that a raw password matches an encoded hash. */
  boolean matches(CharSequence rawPassword, String encodedPassword);
}
